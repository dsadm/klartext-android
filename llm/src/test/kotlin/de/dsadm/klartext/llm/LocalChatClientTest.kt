package de.dsadm.klartext.llm

import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class LocalChatClientTest {
    private fun completion(text: String, stop: Completion.StopReason = Completion.StopReason.END) =
        Completion(text, promptTokens = 10, generatedTokens = 5, firstTokenMillis = 100, totalMillis = 500, stopReason = stop)

    @Test
    fun `returns the trimmed answer and remembers the completion`() = runTest {
        val answer = completion("  Hallo Welt.\n")
        var maxTokens = 0
        val client = LocalChatClient { _, _, max -> maxTokens = max; answer }

        assertEquals("Hallo Welt.", client.complete("system", "hallo welt"))
        assertSame(answer, client.last)
        assertEquals(LocalChatClient.maxTokensFor("hallo welt"), maxTokens)
    }

    @Test
    fun `a cut-off answer means the model failed, but stays visible for the lab`() = runTest {
        val cut = completion("Hallo", Completion.StopReason.MAX_TOKENS)
        val client = LocalChatClient { _, _, _ -> cut }

        val e = assertThrows<ProviderException> { client.complete("s", "u") }
        assertEquals(ProviderError.ModelFailed, e.error)
        assertSame(cut, client.last)
    }

    @Test
    fun `an empty answer is a bad response`() = runTest {
        val client = LocalChatClient { _, _, _ -> completion("  ") }
        assertEquals(ProviderError.BadResponse, assertThrows<ProviderException> { client.complete("s", "u") }.error)
    }

    @Test
    fun `engine failures mean the model failed`() = runTest {
        val client = LocalChatClient { _, _, _ -> throw LlmException("No model loaded") }
        assertEquals(ProviderError.ModelFailed, assertThrows<ProviderException> { client.complete("s", "u") }.error)
        assertNull(client.last)
    }

    @Test
    fun `cancellation is not swallowed`() = runTest {
        val client = LocalChatClient { _, _, _ -> throw CancellationException("weg") }
        assertThrows<CancellationException> { client.complete("s", "u") }
    }

    @Test
    fun `an answer of free length gets room even for a short input`() = runTest {
        var maxTokens = 0
        val client = LocalChatClient { _, _, max -> maxTokens = max; completion("Hallo.") }
        client.completeFreely("s", "kurz")
        assertEquals(1024, maxTokens)
    }

    @Test
    fun `token budget grows with the input and stays within bounds`() {
        assertEquals(128, LocalChatClient.maxTokensFor("kurz"))
        assertEquals(564, LocalChatClient.maxTokensFor("x".repeat(1000)))
        assertEquals(1536, LocalChatClient.maxTokensFor("x".repeat(10_000)))
    }

    @Test
    fun `speed leaves out the first token, which includes reading the prompt`() {
        val c = Completion("t", promptTokens = 100, generatedTokens = 21, firstTokenMillis = 1000, totalMillis = 3000, stopReason = Completion.StopReason.END)
        assertEquals(10.0, c.tokensPerSecond)
        assertNull(c.copy(generatedTokens = 1).tokensPerSecond)
    }
}
