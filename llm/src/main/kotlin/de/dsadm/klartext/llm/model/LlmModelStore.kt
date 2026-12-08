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
import java.io.File
import java.security.MessageDigest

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
 * own files and checks it by size and SHA-256 before it counts as ready. Same approach as the
 * speech model store in :stt, kept separate so several models do not share download state.
 */
class LlmModelStore(private val context: Context, val model: LlmModel) {
    private val downloadManager = context.getSystemService(DownloadManager::class.java)
    private val prefs = context.getSharedPreferences("llm_model_${model.id}", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val _status = MutableStateFlow<LlmModelStatus>(LlmModelStatus.Checking)
    val status: StateFlow<LlmModelStatus> = _status.asStateFlow()

    /** The model file, or null when no app storage is available. */
    val file: File?
        get() = context.getExternalFilesDir(null)?.let { File(it, "$DIR/${model.id}/${model.fileName}") }

    /** Cheap readiness check for the keyboard: the last full verification said ready. */
    val isReady: Boolean get() = prefs.getBoolean(KEY_VERIFIED, false) && file?.length() == model.sizeBytes

    suspend fun startDownload(): Unit = mutex.withLock {
        val target = file ?: run { _status.value = LlmModelStatus.Failed(LlmModelStatus.Reason.NO_STORAGE); return }
        withContext(Dispatchers.IO) {
            cancelPending()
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
        }
        _status.value = LlmModelStatus.Downloading(0, model.sizeBytes)
    }

    suspend fun delete(): Unit = mutex.withLock {
        withContext(Dispatchers.IO) {
            cancelPending()
            file?.parentFile?.deleteRecursively()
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

    private fun verify(): LlmModelStatus {
        val target = file ?: return LlmModelStatus.Failed(LlmModelStatus.Reason.NO_STORAGE)
        if (!target.isFile) return LlmModelStatus.NotLoaded
        if (prefs.getBoolean(KEY_VERIFIED, false) && target.length() == model.sizeBytes) return LlmModelStatus.Ready
        _status.value = LlmModelStatus.Verifying
        // Size first: cheap, and catches truncated downloads without hashing gigabytes.
        return if (target.length() == model.sizeBytes && sha256(target).equals(model.sha256, ignoreCase = true)) {
            prefs.edit { putBoolean(KEY_VERIFIED, true) }
            LlmModelStatus.Ready
        } else {
            target.parentFile?.deleteRecursively()
            LlmModelStatus.Failed(LlmModelStatus.Reason.CORRUPT)
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val DIR = "llm"
        const val KEY_ID = "download_id"
        const val KEY_VERIFIED = "verified"
        const val POLL_MILLIS = 700L
    }
}
