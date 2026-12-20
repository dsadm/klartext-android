package de.dsadm.klartext.llm

import de.dsadm.klartext.llm.model.LlmModelStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** The on-device language model as the settings see it: state, download, delete. A seam for tests. */
interface DeviceModelFiles {
    val status: StateFlow<LlmModelStatus>
    suspend fun startDownload()

    /** Follows the download; emits the current status first. */
    fun observe(): Flow<LlmModelStatus>

    /** Frees the memory and deletes the file. */
    suspend fun delete()
}
