package de.dsadm.klartext.ime

import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ModeRewriter
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import de.dsadm.klartext.core.Mode
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TranscriptPolisherTest {
    @Test
    fun `a voice message transcript is cleaned up like a dictation`() = runTest {
        val polished = TranscriptPolisher().polish("  Wir treffen uns um 9 Uhr 30 im Büro.  ", Mode.WOERTLICH)
        assertEquals(Polished("Wir treffen uns um 9:30 Uhr im Büro."), polished)
    }

    @Test
    fun `an invented credit leaves nothing`() = runTest {
        assertNull(TranscriptPolisher().polish("Untertitel im Auftrag des ZDF, 2021", Mode.WOERTLICH))
    }

    @Test
    fun `a provider mode without provider keeps the cleaned text and says why`() = runTest {
        assertEquals(
            Polished("Ich komme morgen.", Fallback.NoProvider),
            TranscriptPolisher().polish("Ich komme morgen.", Mode.SAUBER),
        )
    }

    @Test
    fun `a provider mode returns the rewritten text`() = runTest {
        val rewriter = ModeRewriter(ChatClient { _, _ -> "Ich komme morgen um 9 Uhr ins Büro." })
        assertEquals(
            Polished("Ich komme morgen um 9 Uhr ins Büro."),
            TranscriptPolisher(rewriter = rewriter).polish("also ich komme ähm morgen um 9 Uhr ins Büro", Mode.SAUBER),
        )
    }

    @Test
    fun `a failed rewrite keeps the cleaned text and names the error`() = runTest {
        val rewriter = ModeRewriter(ChatClient { _, _ -> throw ProviderException(ProviderError.Network) })
        assertEquals(
            Polished("Ich komme morgen.", Fallback.Provider(ProviderError.Network)),
            TranscriptPolisher(rewriter = rewriter).polish("Ich komme morgen.", Mode.LOCKER),
        )
    }
}
