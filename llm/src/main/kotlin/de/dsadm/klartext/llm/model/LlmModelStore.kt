package de.dsadm.klartext.llm.model

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import de.dsadm.klartext.core.files.VerifiedCopy
import java.io.File
import java.io.IOException

/** What the user can see about one language model. */
sealed interface LlmModelStatus {
    data object Checking : LlmModelStatus
    data object NotLoaded : LlmModelStatus
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : LlmModelStatus
    data object Verifying : LlmModelStatus
    data object Ready : LlmModelStatus
    data class Failed(val reason: Reason) : LlmModelStatus

    enum class Reason { NO_STORAGE, NOT_ENOUGH_SPACE, NETWORK, CORRUPT }
}

/**
 * Downloads one GGUF file with the system DownloadManager (no extra permissions) into the app's
 * external files, then copies it into [file] inside the app, checking size and SHA-256 on the way,
 * and deletes the download. The model is only ever loaded from [file]: the external copy could be
 * replaced after the check, the internal one cannot. Same approach as the speech model store in
 * :stt, kept separate so several models do not share download state.
 */
class LlmModelStore(private val context: Context, val model: LlmModel) {
    private val downloadManager = context.getSystemService(DownloadManager::class.java)
    private val prefs = context.getSharedPreferences("llm_model_${model.id}", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val _status = MutableStateFlow<LlmModelStatus>(LlmModelStatus.Checking)
    val status: StateFlow<LlmModelStatus> = _status.asStateFlow()

    /**
     * The checked model file: app-internal and outside backups. Only [VerifiedCopy] puts it here,
     * so a file of the right size has been checked.
     */
    val file: File?
        get() = File(context.noBackupFilesDir, "$DIR/${model.id}/${model.fileName}")

    /** Where DownloadManager writes; null when no external app storage is available. */
    private val download: File?
        get() = context.getExternalFilesDir(null)?.let { File(it, "$DIR/${model.id}/${model.fileName}") }

    /** Cheap readiness check for the keyboard: the file was checked and copied in. */
    val isReady: Boolean get() = prefs.getBoolean(KEY_VERIFIED, false) && file?.length() == model.sizeBytes

    suspend fun startDownload(): Unit = mutex.withLock {
        val target = download ?: run { _status.value = LlmModelStatus.Failed(LlmModelStatus.Reason.NO_STORAGE); return }
        val next = withContext(Dispatchers.IO) {
            // A complete download is still there (e.g. copying it failed for lack of space): check
            // and copy it again instead of fetching gigabytes once more.
            if (target.length() == model.sizeBytes) return@withContext LlmModelStatus.Verifying
            // Download and the checked copy inside the app both need room for a moment.
            if (context.noBackupFilesDir.usableSpace < 2 * model.sizeBytes + SPACE_MARGIN_BYTES) {
                return@withContext LlmModelStatus.Failed(LlmModelStatus.Reason.NOT_ENOUGH_SPACE)
            }
            cancelPending()
            file?.parentFile?.deleteRecursively()
            target.parentFile?.deleteRecursively()
            target.parentFile?.mkdirs()
            val request = DownloadManager.Request(Uri.parse(model.url))
                .setTitle("Klartext · ${model.name}")
                .setDescription(model.fileName)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationInExternalFilesDir(context, null, "$DIR/${model.id}/${model.fileName}")
            val id = downloadManager.enqueue(request)
            prefs.edit {
                putLong(KEY_ID, id)
                putBoolean(KEY_VERIFIED, false)
            }
            LlmModelStatus.Downloading(0, model.sizeBytes)
        }
        _status.value = next
    }

    suspend fun delete(): Unit = mutex.withLock {
        withContext(Dispatchers.IO) {
            cancelPending()
            file?.parentFile?.deleteRecursively()
            download?.parentFile?.deleteRecursively()
            prefs.edit { putBoolean(KEY_VERIFIED, false) }
        }
        _status.value = LlmModelStatus.NotLoaded
    }

    /** Follows a running download and verifies the result; ends once ready, missing or failed. */
    fun observe(): Flow<LlmModelStatus> = flow {
        while (true) {
            val next = mutex.withLock { withContext(Dispatchers.IO) { poll() } }
            _status.value = next
            emit(next)
            if (next !is LlmModelStatus.Downloading) break
            delay(POLL_MILLIS)
        }
    }

    private fun cancelPending() {
        val id = prefs.getLong(KEY_ID, -1)
        if (id >= 0) downloadManager.remove(id)
        prefs.edit { remove(KEY_ID) }
    }

    private fun poll(): LlmModelStatus {
        val id = prefs.getLong(KEY_ID, -1)
        if (id < 0) return verify()
        downloadManager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
            if (!cursor.moveToFirst()) {
                prefs.edit { remove(KEY_ID) }
                return LlmModelStatus.NotLoaded
            }
            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            when (status) {
                DownloadManager.STATUS_FAILED -> {
                    val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    cancelPending()
                    return LlmModelStatus.Failed(
                        if (reason == DownloadManager.ERROR_INSUFFICIENT_SPACE) {
                            LlmModelStatus.Reason.NOT_ENOUGH_SPACE
                        } else {
                            LlmModelStatus.Reason.NETWORK
                        },
                    )
                }
                DownloadManager.STATUS_SUCCESSFUL -> Unit
                else -> return LlmModelStatus.Downloading(bytes.coerceAtLeast(0), model.sizeBytes)
            }
        }
        prefs.edit { remove(KEY_ID) }
        return verify()
    }

    /**
     * Copies a finished download into [file], checking it on the way. Also moves a model
     * downloaded by an older version, which loaded it straight from external storage.
     */
    private fun verify(): LlmModelStatus {
        if (isReady) return LlmModelStatus.Ready
        val target = file ?: return LlmModelStatus.Failed(LlmModelStatus.Reason.NO_STORAGE)
        if (target.length() != model.sizeBytes) {
            val source = download?.takeIf { it.isFile } ?: return LlmModelStatus.NotLoaded
            _status.value = LlmModelStatus.Verifying
            // The download stays until its copy is in, so for a moment the model takes twice the space.
            if (context.noBackupFilesDir.usableSpace < model.sizeBytes + SPACE_MARGIN_BYTES) {
                return LlmModelStatus.Failed(LlmModelStatus.Reason.NOT_ENOUGH_SPACE)
            }
            val good = try {
                VerifiedCopy.copy(source, target, model.sizeBytes, model.sha256)
            } catch (_: IOException) {
                val full = context.noBackupFilesDir.usableSpace < model.sizeBytes + SPACE_MARGIN_BYTES
                return LlmModelStatus.Failed(if (full) LlmModelStatus.Reason.NOT_ENOUGH_SPACE else LlmModelStatus.Reason.NO_STORAGE)
            }
            if (!good) {
                source.parentFile?.deleteRecursively()
                return LlmModelStatus.Failed(LlmModelStatus.Reason.CORRUPT)
            }
        }
        prefs.edit { putBoolean(KEY_VERIFIED, true) }
        download?.parentFile?.deleteRecursively()
        return LlmModelStatus.Ready
    }

    private companion object {
        const val DIR = "llm"
        const val KEY_ID = "download_id"
        const val KEY_VERIFIED = "verified"
        const val POLL_MILLIS = 700L
        const val SPACE_MARGIN_BYTES = 50L * 1024 * 1024
    }
}
