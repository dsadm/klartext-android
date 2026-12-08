package de.dsadm.klartext.llm

/** One answer of the local model with what it cost. */
data class Completion(
    val text: String,
    val promptTokens: Int,
    val generatedTokens: Int,
    /** From the call until the first token was sampled: tokenizing plus reading the whole prompt. */
    val firstTokenMillis: Long,
    val totalMillis: Long,
    val stopReason: StopReason,
) {
    /** Generation speed after the first token; null when there is nothing to measure. */
    val tokensPerSecond: Double?
        get() {
            val millis = totalMillis - firstTokenMillis
            val tokens = generatedTokens - 1
            return if (tokens > 0 && millis > 0) tokens * 1000.0 / millis else null
        }

    enum class StopReason {
        /** The model ended its turn. */
        END,
        /** The token limit cut the answer off. */
        MAX_TOKENS,
        CANCELLED,
        ERROR,
        /** The prompt alone fills the context. */
        PROMPT_TOO_LONG,
        ;

        companion object {
            /** Codes as written by the native bridge. */
            fun fromCode(code: Int): StopReason = entries.getOrElse(code) { ERROR }
        }
    }
}

/** Generates text from an instruction and an input; the seam between [LocalLlm] and its users. */
fun interface TextGenerator {
    suspend fun complete(system: String, user: String, maxTokens: Int): Completion
}
