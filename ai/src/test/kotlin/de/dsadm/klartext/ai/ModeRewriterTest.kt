package de.dsadm.klartext.ai

import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.ai.EmojiTextSettings
import de.dsadm.klartext.core.ai.TextImprovementSettings
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModeRewriterTest {
    /** Records what the provider got and answers with [answer] or throws [error]. */
    private class FakeClient(var answer: String = "Hallo Welt.", var error: ProviderError? = null) : ChatClient {
        val calls = mutableListOf<Pair<String, String>>()
        override suspend fun complete(system: String, user: String): String {
            calls += system to user
            error?.let { throw ProviderException(it) }
            return answer
        }
        val system get() = calls.single().first
        val user get() = calls.single().second
    }

    private val german = "also ich wollte nur sagen dass wir das morgen machen"
    private val english = "so I just wanted to say that we will do this tomorrow and it is fine"

    @Test
    fun `woertlich never calls the provider and keeps the text`() = runTest {
        val client = FakeClient()
        val result = ModeRewriter(client).rewrite(german, Mode.WOERTLICH, customTerms = listOf("Klartext"))
        assertEquals(RewriteResult.Rewritten(german), result)
        assertTrue(client.calls.isEmpty())
    }

    @Test
    fun `sauber sends the neutral editor prompt with terms, dictation rules and frame, and the framed transcript`() = runTest {
        val client = FakeClient()

        val result = ModeRewriter(client).rewrite(german, Mode.SAUBER, customTerms = listOf("Klartext", "n8n"))

        assertEquals(RewriteResult.Rewritten("Hallo Welt."), result)
        val system = client.system
        assertTrue(system.startsWith("Du bist ein Lektor und Schreibassistent."))
        assertTrue(system.contains("- Verwende einen neutralen, klaren Ton"))
        assertTrue(system.contains("Diese Eigennamen und Fachbegriffe müssen exakt so geschrieben werden: Klartext, n8n"))
        assertTrue(system.contains("Der Nutzer schickt dir ein gesprochenes Transkript."))
        // Blitztext order: mode instruction, dictation rules, frame last.
        assertTrue(system.indexOf("Eigennamen") < system.indexOf("gesprochenes Transkript"))
        assertTrue(system.endsWith("Gib nur den bearbeiteten Text zurück, ohne diese Markierungen."))
        assertEquals("Bearbeite diesen diktierten Text:\n⟦TEXT⟧\n$german\n⟦/TEXT⟧", client.user)
    }

    @Test
    fun `the chosen tone reaches the sauber instruction in both languages`() = runTest {
        val expected = mapOf(
            TextImprovementSettings.TextTone.FORMAL to ("formellen, professionellen Ton" to "formal, professional tone"),
            TextImprovementSettings.TextTone.NEUTRAL to ("neutralen, klaren Ton" to "neutral, clear tone"),
            TextImprovementSettings.TextTone.CASUAL to ("lockeren, natürlichen Ton" to "relaxed, natural tone"),
        )
        for ((tone, texts) in expected) {
            val de = FakeClient()
            ModeRewriter(de, sauberTone = tone).rewrite(german, Mode.SAUBER, emptyList())
            assertTrue(texts.first in de.system, "$tone: ${de.system}")
            val en = FakeClient()
            ModeRewriter(en, sauberTone = tone).rewrite(english, Mode.SAUBER, emptyList())
            assertTrue(texts.second in en.system, "$tone: ${en.system}")
        }
    }

    @Test
    fun `the tone leaves gelassen and locker as they are`() = runTest {
        for (mode in listOf(Mode.GELASSEN, Mode.LOCKER)) {
            val plain = FakeClient()
            ModeRewriter(plain).rewrite(german, mode, emptyList())
            val formal = FakeClient()
            ModeRewriter(formal, sauberTone = TextImprovementSettings.TextTone.FORMAL).rewrite(german, mode, emptyList())
            assertEquals(plain.system, formal.system)
        }
    }

    @Test
    fun `gelassen sends the calm-down prompt, with the terms too`() = runTest {
        val client = FakeClient()
        ModeRewriter(client).rewrite(german, Mode.GELASSEN, customTerms = listOf("Klartext"))
        assertTrue(client.system.startsWith("Du erhältst ein emotional gesprochenes Transkript."))
        assertTrue(client.system.contains("exakt so geschrieben werden: Klartext"))
    }

    @Test
    fun `without terms there is no terms line`() = runTest {
        val client = FakeClient()
        ModeRewriter(client).rewrite(german, Mode.LOCKER, customTerms = emptyList())
        assertFalse(client.system.contains("Eigennamen"))
    }

    @Test
    fun `locker sends the emoji prompt with medium density`() = runTest {
        val client = FakeClient()
        ModeRewriter(client).rewrite(german, Mode.LOCKER, customTerms = emptyList())
        assertTrue(client.system.startsWith("Du erhältst ein gesprochenes Transkript. Gib den Text möglichst originalgetreu zurück, aber füge passende Emojis ein."))
        assertTrue(client.system.contains("etwa alle ein bis zwei Sätze"))
    }

    @Test
    fun `locker with few emojis asks for one or two per paragraph`() = runTest {
        val client = FakeClient()
        ModeRewriter(client, lockerEmojis = EmojiTextSettings.EmojiDensity.WENIG).rewrite(german, Mode.LOCKER, customTerms = emptyList())
        assertTrue(client.system.contains("maximal ein bis zwei pro Absatz"))
    }

    @Test
    fun `locker without emojis asks for a casual tone and no emojis`() = runTest {
        val client = FakeClient()
        ModeRewriter(client, lockerEmojis = null).rewrite(german, Mode.LOCKER, customTerms = listOf("Klartext"))
        assertTrue(client.system.contains("Verwende einen lockeren, natürlichen Ton"))
        assertTrue(client.system.contains("Füge keine Emojis ein"))
        assertTrue(!client.system.contains("füge passende Emojis ein"))
        assertTrue(client.system.contains("Klartext"))
    }

    @Test
    fun `an english dictation gets english instructions and frame`() = runTest {
        val client = FakeClient()
        ModeRewriter(client).rewrite(english, Mode.SAUBER, customTerms = listOf("Klartext"))
        assertTrue(client.system.startsWith("You are an editor and writing assistant."))
        assertTrue(client.system.contains("must be spelled exactly like this: Klartext"))
        assertEquals("Edit this dictated text:\n⟦TEXT⟧\n$english\n⟦/TEXT⟧", client.user)
    }

    @Test
    fun `an answer wrapped in the markers is unwrapped`() = runTest {
        val client = FakeClient(answer = "⟦TEXT⟧\n  Hallo Welt.  \n⟦/TEXT⟧\n")
        assertEquals(RewriteResult.Rewritten("Hallo Welt."), ModeRewriter(client).rewrite(german, Mode.SAUBER, emptyList()))
    }

    @Test
    fun `a provider failure is passed on`() = runTest {
        val client = FakeClient(error = ProviderError.RateLimited)
        assertEquals(RewriteResult.Failed(ProviderError.RateLimited), ModeRewriter(client).rewrite(german, Mode.SAUBER, emptyList()))
    }

    @Test
    fun `an answer instead of an edit fails`() = runTest {
        val client = FakeClient(answer = "Es tut mir leid, aber ich kann dabei nicht helfen.")
        assertEquals(RewriteResult.Failed(ProviderError.BadResponse), ModeRewriter(client).rewrite(german, Mode.GELASSEN, emptyList()))
    }

    @Test
    fun `left-over markers fail`() = runTest {
        val client = FakeClient(answer = "Hallo ⟦TEXT⟧ Welt.")
        assertEquals(RewriteResult.Failed(ProviderError.BadResponse), ModeRewriter(client).rewrite(german, Mode.LOCKER, emptyList()))
    }

    @Test
    fun `the nothing-recognized marker fails`() = runTest {
        val client = FakeClient(answer = "KEINE_AUFNAHME_ERKANNT")
        assertEquals(RewriteResult.Failed(ProviderError.BadResponse), ModeRewriter(client).rewrite(german, Mode.GELASSEN, emptyList()))
    }

    @Test
    fun `a deadline nobody said is removed from to-dos`() = runTest {
        val client = FakeClient(answer = "To-dos:\n- Bericht schreiben (bis Freitag)")
        val result = ModeRewriter(client).rewrite("wir müssen noch den bericht schreiben", Mode.SAUBER, emptyList())
        assertEquals(RewriteResult.Rewritten("To-dos:\n- Bericht schreiben"), result)
    }

    @Test
    fun `swiss spelling asks the model for it and applies it to the answer`() = runTest {
        val client = FakeClient(answer = "Wir treffen uns an der Hauptstraße.")
        val result = ModeRewriter(client, swissSpelling = true).rewrite(german, Mode.SAUBER, emptyList())
        assertEquals(RewriteResult.Rewritten("Wir treffen uns an der Hauptstrasse."), result)
        assertTrue(client.system.contains("Schweizer Rechtschreibung"))
        // The frame stays last, right after the Swiss rules.
        assertTrue(client.system.endsWith("ohne diese Markierungen."))
    }

    @Test
    fun `quotes the model put around the whole answer are removed`() = runTest {
        val client = FakeClient(answer = "„Ich komme morgen und bringe die Unterlagen mit.“")
        val result = ModeRewriter(client).rewrite(german, Mode.GELASSEN, customTerms = emptyList())
        assertEquals(RewriteResult.Rewritten("Ich komme morgen und bringe die Unterlagen mit."), result)
    }

    @Test
    fun `quotes the speaker dictated stay`() = runTest {
        val client = FakeClient(answer = "\"Morgen\" hat er gesagt, \"ganz sicher\".")
        val result = ModeRewriter(client).rewrite("\"morgen\" hat er gesagt \"ganz sicher\"", Mode.SAUBER, customTerms = emptyList())
        assertEquals(RewriteResult.Rewritten("\"Morgen\" hat er gesagt, \"ganz sicher\"."), result)
    }

    @Test
    fun `gelassen writes as the speaker to the same recipients and starts without a preamble`() = runTest {
        val client = FakeClient()
        ModeRewriter(client).rewrite(german, Mode.GELASSEN, customTerms = emptyList())
        assertTrue("Schreibe als die Person, die spricht" in client.system, client.system)
        assertTrue("Antworte nicht auf die Nachricht" in client.system, client.system)
        assertTrue("ohne Einleitung" in client.system, client.system)
        // Naming "du" and "Sie" made the model open with a bare "Sie,".
        assertFalse("Sie bleibt Sie" in client.system, client.system)
    }

    @Test
    fun `quotes stay when the speaker said Anführungszeichen`() = runTest {
        val client = FakeClient(answer = "„Ich bin dann mal weg.“")
        val result = ModeRewriter(client).rewrite("Anführungszeichen ich bin dann mal weg Anführungszeichen", Mode.SAUBER, customTerms = emptyList())
        assertEquals(RewriteResult.Rewritten("„Ich bin dann mal weg.“"), result)
    }

    @Test
    fun `an answer in the other language fails`() = runTest {
        val toEnglish = FakeClient(answer = "I just wanted to say that we will do this tomorrow.")
        assertEquals(RewriteResult.Failed(ProviderError.BadResponse), ModeRewriter(toEnglish).rewrite(german, Mode.SAUBER, emptyList()))
        val toGerman = FakeClient(answer = "Ich wollte nur sagen, dass wir das morgen machen und es gut ist.")
        assertEquals(RewriteResult.Failed(ProviderError.BadResponse), ModeRewriter(toGerman).rewrite(english, Mode.LOCKER, emptyList()))
    }
}
