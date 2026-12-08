package de.dsadm.klartext.stt.model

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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** What the user can see about the speech model. */
sealed interface ModelStatus {
    data object Checking : ModelStatus
    data object NotLoaded : ModelStatus
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : ModelStatus
    data object Verifying : ModelStatus
    data object Ready : ModelStatus
    data class Failed(val reason: Reason) : ModelStatus

    enum class Reason { NO_STORAGE, NOT_ENOUGH_SPACE, NETWORK, CORRUPT }
}

/**
 * Downloads the model with the system DownloadManager (no extra permissions, survives process
 * death), then verifies every file by SHA-256 before it counts as ready. Files live in the app's
 * own external files directory, which is removed together with the app.
 *
 * One store per model: each needs its own [prefsName] so download ids and the verified flag of
 * different models don't mix. The defaults are the speech model (Parakeet).
 */
class ModelStore(
    private val context: Context,
    val spec: ModelSpec = Parakeet.spec,
    prefsName: String = "model_downloads",
    private val downloadTitle: String = "Klartext · Sprachmodell",
) {
    private val downloadManager = context.getSystemService(DownloadManager::class.java)
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val _status = MutableStateFlow<ModelStatus>(ModelStatus.Checking)
    val status: StateFlow<ModelStatus> = _status.asStateFlow()

    /** Directory holding the model files, or null when no app storage is available. */
    val directory: File?
        get() = context.getExternalFilesDir(null)?.let { File(it, "models/${spec.id}") }

    /** Cheap readiness check for the keyboard: the last full verification said ready. */
    val isReady: Boolean get() = prefs.getBoolean(KEY_VERIFIED, false) && directory?.let { dir ->
        spec.files.all { File(dir, it.name).length() == it.sizeBytes }
    } == true

    /** Starts (or restarts) the download of all files. */
    suspend fun startDownload(): Unit = mutex.withLock {
        val dir = directory ?: run { _status.value = ModelStatus.Failed(ModelStatus.Reason.NO_STORAGE); return }
        withContext(Dispatchers.IO) {
            cancelPending()
            dir.mkdirs()
            dir.listFiles()?.forEach { it.delete() }
            val ids = spec.files.map { file ->
                val request = DownloadManager.Request(Uri.parse(file.url))
                    .setTitle(downloadTitle)
                    .setDescription(file.name)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setDestinationInExternalFilesDir(context, null, "models/${spec.id}/${file.name}")
                downloadManager.enqueue(request)
            }
            prefs.edit {
                putString(KEY_IDS, ids.joinToString(","))
                putBoolean(KEY_VERIFIED, false)
            }
        }
        _status.value = ModelStatus.Downloading(0, spec.totalBytes)
    }

    /** Removes the model and any running download. */
    suspend fun delete(): Unit = mutex.withLock {
        withContext(Dispatchers.IO) {
            cancelPending()
            directory?.deleteRecursively()
            prefs.edit { putBoolean(KEY_VERIFIED, false) }
        }
        _status.value = ModelStatus.NotLoaded
    }

    /**
     * Follows running downloads and verifies the result. Collect it while a screen shows the
     * model state; it ends once the model is ready, missing or failed.
     */
    fun observe(): Flow<ModelStatus> = kotlinx.coroutines.flow.flow {
        while (true) {
            val next = mutex.withLock { withContext(Dispatchers.IO) { poll() } }
            _status.value = next
            emit(next)
            if (next !is ModelStatus.Downloading) break
            delay(POLL_MILLIS)
        }
    }

    private fun pendingIds(): LongArray =
        prefs.getString(KEY_IDS, null)?.split(',')?.mapNotNull { it.toLongOrNull() }?.toLongArray() ?: LongArray(0)

    private fun cancelPending() {
        val ids = pendingIds()
        if (ids.isNotEmpty()) downloadManager.remove(*ids)
        prefs.edit { remove(KEY_IDS) }
    }

    private fun poll(): ModelStatus {
        val ids = pendingIds()
        if (ids.isEmpty()) return verify()
        var downloaded = 0L
        var running = false
        downloadManager.query(DownloadManager.Query().setFilterById(*ids)).use { cursor ->
            if (cursor.count < ids.size) {
                // A download was removed from outside (e.g. cleared in the system app).
                prefs.edit { remove(KEY_IDS) }
                return ModelStatus.NotLoaded
            }
            val statusCol = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            val bytesCol = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val reasonCol = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)
            while (cursor.moveToNext()) {
                when (cursor.getInt(statusCol)) {
                    DownloadManager.STATUS_FAILED -> {
                        cancelPending()
                        val reason = if (cursor.getInt(reasonCol) == DownloadManager.ERROR_INSUFFICIENT_SPACE) {
                            ModelStatus.Reason.NOT_ENOUGH_SPACE
                        } else {
                            ModelStatus.Reason.NETWORK
                        }
                        return ModelStatus.Failed(reason)
                    }
                    DownloadManager.STATUS_SUCCESSFUL -> Unit
                    else -> running = true
                }
                downloaded += cursor.getLong(bytesCol).coerceAtLeast(0)
            }
        }
        if (running) return ModelStatus.Downloading(downloaded, spec.totalBytes)
        prefs.edit { remove(KEY_IDS) }
        return verify()
    }

    private fun verify(): ModelStatus {
        val dir = directory ?: return ModelStatus.Failed(ModelStatus.Reason.NO_STORAGE)
        if (prefs.getBoolean(KEY_VERIFIED, false) && isReady) return ModelStatus.Ready
        if (!dir.exists()) return ModelStatus.NotLoaded
        _status.value = ModelStatus.Verifying
        return when (ModelVerifier.check(dir, spec)) {
            ModelCheck.Ready -> {
                prefs.edit { putBoolean(KEY_VERIFIED, true) }
                ModelStatus.Ready
            }
            is ModelCheck.Missing -> ModelStatus.NotLoaded
            is ModelCheck.Corrupt -> {
                dir.deleteRecursively()
                ModelStatus.Failed(ModelStatus.Reason.CORRUPT)
            }
        }
    }

    private companion object {
        const val KEY_IDS = "download_ids"
        const val KEY_VERIFIED = "verified"
        const val POLL_MILLIS = 700L
    }
}
