package de.dsadm.klartext.llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** The local model could not be loaded or did not answer. */
class LlmException(message: String) : Exception(message)

/**
 * A GGUF model running on the phone's CPU through llama.cpp. Everything native runs on one own
 * background thread, one call at a time; nothing leaves the device.
 *
 * @param threads CPU threads for prompt and generation.
 */
class LocalLlm(val threads: Int = defaultThreads()) : TextGenerator, AutoCloseable {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "klartext-llm") }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val mutex = Mutex()

    @Volatile private var session: LlamaBridge.Session? = null
    @Volatile private var closed = false
    // Numbers each completion, so a cancel only ever stops the call it was meant for.
    private val generations = AtomicLong()

    /** Name of the CPU backend library in use, known after the first [load]. */
    @Volatile var backend: String = ""
        private set

    val isLoaded: Boolean get() = session != null

    /** Loads [modelPath], replacing a model loaded before. */
    suspend fun load(modelPath: String, contextSize: Int = DEFAULT_CONTEXT) = mutex.withLock {
        check(!closed) { "LocalLlm is closed" }
        withContext(dispatcher) {
            backend = LlamaBridge.backendInit()
            if (backend.isEmpty()) throw LlmException("No CPU backend fits this device")
            freeLoaded()
            session = LlamaBridge.open(modelPath, contextSize, threads) ?: throw LlmException("Model could not be loaded")
        }
    }

    /** Frees the model's memory; [load] can bring it back. */
    suspend fun unload() = mutex.withLock { withContext(dispatcher) { freeLoaded() } }

    /**
     * Answers [user] under the instruction [system], using the model's chat template and
     * near-greedy sampling. Cancelling the coroutine stops the generation within one token.
     */
    override suspend fun complete(system: String, user: String, maxTokens: Int): Completion = mutex.withLock {
        val current = session
        if (closed || current == null) throw LlmException("No model loaded")
        val generation = generations.incrementAndGet()
        coroutineScope {
            val run = async(dispatcher) {
                val stats = LongArray(LlamaBridge.Stats.SIZE)
                val bytes = current.complete(generation, system, user, maxTokens, TEMPERATURE, SEED, stats)
                Completion(
                    text = bytes.toString(Charsets.UTF_8),
                    promptTokens = stats[LlamaBridge.Stats.PROMPT_TOKENS].toInt(),
                    generatedTokens = stats[LlamaBridge.Stats.GENERATED_TOKENS].toInt(),
                    firstTokenMillis = stats[LlamaBridge.Stats.FIRST_TOKEN_MICROS] / 1000,
                    totalMillis = stats[LlamaBridge.Stats.TOTAL_MICROS] / 1000,
                    stopReason = Completion.StopReason.fromCode(stats[LlamaBridge.Stats.STOP].toInt()),
                    cachedTokens = stats[LlamaBridge.Stats.CACHED_TOKENS].toInt(),
                )
            }
            try {
                run.await()
            } catch (e: CancellationException) {
                // Safe even if the session was freed meanwhile, and harmless if the call already ended.
                current.cancel(generation)
                throw e
            }
        }
    }

    /** Processes the instruction now, e.g. while the user still speaks; the answer then starts sooner. */
    override suspend fun prepare(system: String) {
        complete(system, user = "", maxTokens = 0)
    }

    /** Stops a running generation and frees the model once it has returned. Does not block. */
    override fun close() {
        if (closed) return
        closed = true
        session?.cancel(Long.MAX_VALUE)
        // Same single thread as every native call, so this runs after a generation has stopped.
        executor.execute { freeLoaded() }
        executor.shutdown()
    }

    private fun freeLoaded() {
        val current = session ?: return
        session = null
        current.close()
    }

    companion object {
        const val DEFAULT_CONTEXT = 4096
        const val TEMPERATURE = 0.2f
        /** Fixed, so runs with the same input are comparable. */
        const val SEED = 42

        /** Half the cores, 2 to 4: the big cores do the work, the rest keep the phone responsive. */
        fun defaultThreads(): Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
    }
}
