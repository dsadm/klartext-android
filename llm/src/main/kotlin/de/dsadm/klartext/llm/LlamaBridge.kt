package de.dsadm.klartext.llm

/**
 * The native side in `klartext_llm.cpp`. Calls must not overlap for one handle, except [cancel].
 * Kept by name in consumer-rules.pro, because the JNI symbols are derived from class and method names.
 */
internal object LlamaBridge {
    init {
        System.loadLibrary("klartext_llm")
    }

    /** Loads the best CPU backend for this phone once; returns its library name, empty if none fits. */
    external fun backendInit(): String

    /** Loads a GGUF model and creates a context; 0 on failure. */
    external fun load(path: String, contextSize: Int, threads: Int): Long

    /**
     * Applies the model's chat template, generates up to [maxTokens] tokens and returns the UTF-8
     * bytes of the answer. Fills [stats] (see [Stats]). The start the prompt shares with the previous
     * one is reused from memory; [maxTokens] 0 only processes the prompt for such a later call.
     */
    external fun complete(
        handle: Long,
        system: String,
        user: String,
        maxTokens: Int,
        temperature: Float,
        seed: Int,
        stats: LongArray,
    ): ByteArray

    /** Makes a running [complete] stop at the next step; safe from any thread. */
    external fun cancel(handle: Long)

    external fun free(handle: Long)

    /** Positions in the stats array of [complete]. */
    object Stats {
        const val PROMPT_TOKENS = 0
        const val GENERATED_TOKENS = 1
        const val FIRST_TOKEN_MICROS = 2
        const val TOTAL_MICROS = 3
        const val STOP = 4
        const val CACHED_TOKENS = 5
        const val SIZE = 6
    }
}
