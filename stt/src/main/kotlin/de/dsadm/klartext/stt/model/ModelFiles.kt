package de.dsadm.klartext.stt.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** What screens need of a downloaded model: state, download and size. A seam for tests on the JVM. */
interface ModelFiles {
    val status: StateFlow<ModelStatus>
    val isReady: Boolean

    /** Size of all files together, for the consent text. */
    val totalBytes: Long

    suspend fun startDownload()

    /** Follows the download; emits the current status first. */
    fun observe(): Flow<ModelStatus>
}
