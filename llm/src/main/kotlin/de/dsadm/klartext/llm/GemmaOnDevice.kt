package de.dsadm.klartext.llm

import android.content.Context
import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.OnDeviceModel
import de.dsadm.klartext.llm.model.LlmModelStore
import de.dsadm.klartext.llm.model.LlmModels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The provider "Auf dem Gerät": Gemma 3 4B (see docs/adr/0001). The model is loaded on the first
 * request and freed after two idle minutes, because it takes about 5 GB of memory.
 */
class GemmaOnDevice(context: Context) : OnDeviceModel, DeviceModelFiles {
    val store = LlmModelStore(context.applicationContext, LlmModels.gemma3_4b)

    private val model = OnDemand(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        idleMillis = IDLE_MILLIS,
        open = {
            val file = store.file ?: throw LlmException("No app storage")
            LocalLlm().also { llm ->
                try {
                    llm.load(file.path)
                } catch (e: Exception) {
                    llm.close()
                    throw e
                }
            }
        },
        close = { it.close() },
    )

    private val generator = object : TextGenerator {
        override suspend fun complete(system: String, user: String, maxTokens: Int) =
            model.use { it.complete(system, user, maxTokens) }

        override suspend fun prepare(system: String) = model.use { it.prepare(system) }
    }

    override val isReady: Boolean get() = store.isReady

    override val client: ChatClient = LocalChatClient(generator)

    /** Frees the memory now, e.g. before the model file is deleted or the lab loads its own copy. */
    suspend fun release() = model.release()

    override val status get() = store.status
    override suspend fun startDownload() = store.startDownload()
    override fun observe() = store.observe()

    override suspend fun delete() {
        release()
        store.delete()
    }

    private companion object {
        const val IDLE_MILLIS = 120_000L
    }
}
