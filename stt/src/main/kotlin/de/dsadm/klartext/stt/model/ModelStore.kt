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
import de.dsadm.klartext.core.files.VerifiedCopy
import java.io.File
import java.io.IOException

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
 * death) into the app's external files directory, then copies every file into [directory] inside
 * the app, checking its SHA-256 on the way, and deletes the download. Models are only ever loaded
 * from [directory]: the external copy could be replaced after the check (USB, or other apps with
 * the storage permission on Android 8–10), the internal one cannot.
 *
 * One store per model: each needs its own [prefsName] so download ids and the verified flag of
 * different models don't mix. The defaults are the speech model (Parakeet).
 */
class ModelStore(
    private val context: Context,
    val spec: ModelSpec = Parakeet.spec,
    prefsName: String = "model_downloads",
    private val downloadTitle: String = "Klartext · Sprachmodell",
) : ModelFiles {
    private val downloadManager = context.getSystemService(DownloadManager::class.java)
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val _status = MutableStateFlow<ModelStatus>(ModelStatus.Checking)
    override val status: StateFlow<ModelStatus> = _status.asStateFlow()
    override val totalBytes: Long get() = spec.totalBytes

    /**
     * Directory holding the checked model files: app-internal and outside backups. Only
     * [VerifiedCopy] puts files here, so a file of the right size in it has been checked.
     */
    val directory: File?
        get() = File(context.noBackupFilesDir, "models/${spec.id}")

    /** Where DownloadManager writes; null when no external app storage is available. */
    private val downloadDirectory: File?
        get() = context.getExternalFilesDir(null)?.let { File(it, "models/${spec.id}") }

    /** Cheap readiness check for the keyboard: the files were checked and copied in. */
    override val isReady: Boolean get() = prefs.getBoolean(KEY_VERIFIED, false) && directory?.let { dir ->
        spec.files.all { File(dir, it.name).length() == it.sizeBytes }
    } == true

    /** Starts (or restarts) the download of all files. */
    override suspend fun startDownload(): Unit = mutex.withLock {
        val dir = downloadDirectory ?: run { _status.value = ModelStatus.Failed(ModelStatus.Reason.NO_STORAGE); return }
        val next = withContext(Dispatchers.IO) {
            // Complete downloads are still there (e.g. copying failed for lack of space): check and
            // copy them again instead of fetching everything once more.
            if (spec.files.all { File(dir, it.name).length() == it.sizeBytes }) return@withContext ModelStatus.Verifying
            // Download and the checked copy inside the app both need room for a moment.
            if (context.noBackupFilesDir.usableSpace < 2 * spec.totalBytes + SPACE_MARGIN_BYTES) {
                return@withContext ModelStatus.Failed(ModelStatus.Reason.NOT_ENOUGH_SPACE)
            }
            cancelPending()
            directory?.deleteRecursively()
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
            ModelStatus.Downloading(0, spec.totalBytes)
        }
        _status.value = next
    }

    /** Removes the model and any running download. */
    suspend fun delete(): Unit = mutex.withLock {
        withContext(Dispatchers.IO) {
            cancelPending()
            directory?.deleteRecursively()
            downloadDirectory?.deleteRecursively()
            prefs.edit { putBoolean(KEY_VERIFIED, false) }
        }
        _status.value = ModelStatus.NotLoaded
    }

    /**
     * Follows running downloads and verifies the result. Collect it while a screen shows the
     * model state; it ends once the model is ready, missing or failed.
     */
    override fun observe(): Flow<ModelStatus> = kotlinx.coroutines.flow.flow {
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

    /**
     * Copies finished downloads into [directory], checking each on the way. Also moves models
     * downloaded by older versions, which loaded them straight from external storage.
     */
    private fun verify(): ModelStatus {
        if (isReady) return ModelStatus.Ready
        val dir = directory ?: return ModelStatus.Failed(ModelStatus.Reason.NO_STORAGE)
        val download = downloadDirectory
        val toCopy = spec.files.filter { File(dir, it.name).length() != it.sizeBytes }
        val sources = toCopy.map { file -> download?.let { File(it, file.name) }?.takeIf { it.isFile } ?: return ModelStatus.NotLoaded }
        if (toCopy.isNotEmpty()) {
            _status.value = ModelStatus.Verifying
            // The download stays until its copy is in, so for a moment the model takes twice the space.
            if (context.noBackupFilesDir.usableSpace < toCopy.sumOf { it.sizeBytes } + SPACE_MARGIN_BYTES) {
                return ModelStatus.Failed(ModelStatus.Reason.NOT_ENOUGH_SPACE)
            }
            for ((file, source) in toCopy.zip(sources)) {
                val good = try {
                    VerifiedCopy.copy(source, File(dir, file.name), file.sizeBytes, file.sha256)
                } catch (_: IOException) {
                    val full = context.noBackupFilesDir.usableSpace < file.sizeBytes + SPACE_MARGIN_BYTES
                    return ModelStatus.Failed(if (full) ModelStatus.Reason.NOT_ENOUGH_SPACE else ModelStatus.Reason.NO_STORAGE)
                }
                if (!good) {
                    download?.deleteRecursively()
                    return ModelStatus.Failed(ModelStatus.Reason.CORRUPT)
                }
            }
        }
        prefs.edit { putBoolean(KEY_VERIFIED, true) }
        download?.deleteRecursively()
        return ModelStatus.Ready
    }

    private companion object {
        const val KEY_IDS = "download_ids"
        const val KEY_VERIFIED = "verified"
        const val POLL_MILLIS = 700L
        const val SPACE_MARGIN_BYTES = 50L * 1024 * 1024
    }
}
