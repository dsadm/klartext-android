package de.dsadm.klartext.llm

import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import kotlinx.coroutines.CancellationException

/**
 * Lets [de.dsadm.klartext.ai.ModeRewriter] drive the local model with the production prompts,
 * guards and filters. A model that cannot start or stops early is [ProviderError.ModelFailed], an
 * empty answer [ProviderError.BadResponse]; callers fall back to the word-for-word text exactly as
 * with a remote provider, and can say which of the two happened.
 */
class LocalChatClient(private val generator: TextGenerator) : ChatClient {
    /** The last completion, also when it was rejected; for measurements in the lab. */
    @Volatile var last: Completion? = null
        private set

    override suspend fun complete(system: String, user: String): String = complete(system, user, maxTokensFor(user))

    override suspend fun completeFreely(system: String, user: String): String =
        complete(system, user, maxOf(FREE_TOKENS, maxTokensFor(user)))

    private suspend fun complete(system: String, user: String, maxTokens: Int): String {
        last = null
        val completion = try {
            generator.complete(system, user, maxTokens)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ProviderException(ProviderError.ModelFailed)
        }
        last = completion
        val text = completion.text.trim()
        // A cut-off answer would silently lose the end of the dictation.
        if (completion.stopReason != Completion.StopReason.END) throw ProviderException(ProviderError.ModelFailed)
        if (text.isEmpty()) throw ProviderException(ProviderError.BadResponse)
        return text
    }

    override suspend fun prepare(system: String) {
        try {
            generator.prepare(system)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Only a head start; the rewrite itself reports a failing model.
        }
    }

    companion object {
        /** About 3,000 characters of German, and still a quarter of the model's context. */
        const val FREE_TOKENS = 1024

        /**
         * Room for the rewritten text: German runs at roughly 3–4 characters per token, a rewrite is
         * about as long as the input (Locker adds emojis), plus some slack for short dictations.
         */
        fun maxTokensFor(user: String): Int = (user.length / 2 + 64).coerceIn(128, 1536)
    }
}
