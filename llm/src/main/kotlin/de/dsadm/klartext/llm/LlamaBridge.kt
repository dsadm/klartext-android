package de.dsadm.klartext.llm

/**
 * The native side in `klartext_llm.cpp`. The `external`s are private: callers go through
 * [backendInit] and [Session], which check every argument and own the native handle.
 * Kept by name in consumer-rules.pro, because the JNI symbols are derived from class and method names.
 */
internal object LlamaBridge {
    init {
        System.loadLibrary("klartext_llm")
    }

    const val MAX_CONTEXT = 32_768
    const val MAX_THREADS = 16
    const val MAX_TOKENS = 8_192

    /** Loads the best CPU backend for this phone once; returns its library name, empty if none fits. */
    fun backendInit(): String = nativeBackendInit()

    /** Loads a GGUF model and creates a context; null when the file cannot be loaded. */
    fun open(path: String, contextSize: Int, threads: Int): Session? {
        require(path.isNotEmpty()) { "empty model path" }
        require(contextSize in 1..MAX_CONTEXT) { "contextSize $contextSize out of range" }
        require(threads in 1..MAX_THREADS) { "threads $threads out of range" }
        val handle = nativeLoad(path, contextSize, threads)
        return if (handle == 0L) null else Session(handle)
    }

    /**
     * One loaded model. [complete] must not overlap with itself or with [close]; [cancel] is safe
     * from any thread at any time, also after [close].
     */
    class Session internal constructor(private var handle: Long) : AutoCloseable {
        // Shared by cancel and close, so cancel never reaches a freed session.
        private val lock = Any()

        /**
         * Applies the model's chat template, generates up to [maxTokens] tokens and returns the
         * UTF-8 bytes of the answer. Fills [stats] (see [Stats]). The start the prompt shares with
         * the previous one is reused from memory; [maxTokens] 0 only processes the prompt for such a
         * later call. [generation] identifies this call for [cancel]; it must grow from call to call.
         */
        fun complete(
            generation: Long,
            system: String,
            user: String,
            maxTokens: Int,
            temperature: Float,
            seed: Int,
            stats: LongArray,
        ): ByteArray {
            require(generation > 0) { "generation must be positive" }
            require(maxTokens in 0..MAX_TOKENS) { "maxTokens $maxTokens out of range" }
            require(temperature.isFinite() && temperature >= 0f) { "bad temperature" }
            require(stats.size == Stats.SIZE) { "stats needs ${Stats.SIZE} slots" }
            val h = synchronized(lock) { handle }
            check(h != 0L) { "session is closed" }
            return nativeComplete(h, generation, system, user, maxTokens, temperature, seed, stats)
        }

        /** Stops the call with [generation] (and all earlier ones), also if it has not started yet. */
        fun cancel(generation: Long) = synchronized(lock) {
            if (handle != 0L) nativeCancel(handle, generation)
        }

        override fun close() {
            val h = synchronized(lock) { handle.also { handle = 0L } }
            if (h != 0L) nativeFree(h)
        }
    }

    /** Positions in the stats array of [Session.complete]. */
    object Stats {
        const val PROMPT_TOKENS = 0
        const val GENERATED_TOKENS = 1
        const val FIRST_TOKEN_MICROS = 2
        const val TOTAL_MICROS = 3
        const val STOP = 4
        const val CACHED_TOKENS = 5
        const val SIZE = 6
    }

    private external fun nativeBackendInit(): String

    private external fun nativeLoad(path: String, contextSize: Int, threads: Int): Long

    private external fun nativeComplete(
        handle: Long,
        generation: Long,
        system: String,
        user: String,
        maxTokens: Int,
        temperature: Float,
        seed: Int,
        stats: LongArray,
    ): ByteArray

    private external fun nativeCancel(handle: Long, generation: Long)

    private external fun nativeFree(handle: Long)
}
