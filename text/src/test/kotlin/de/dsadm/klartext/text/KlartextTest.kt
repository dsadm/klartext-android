package de.dsadm.klartext.text

import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.ai.EmojiTextSettings
import de.dsadm.klartext.core.support.GermanVariant
import de.dsadm.klartext.data.DictationSettings
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KlartextTest {
    private val cloud = DictationSettings(provider = ProviderConfig(ProviderKind.OPENAI))
    private val onDevice = DictationSettings(provider = ProviderConfig(ProviderKind.ON_DEVICE))

    /** Counts how often the Anbieter was asked to read an instruction ahead. */
    private class PreparingClient : ChatClient {
        var prepared = 0
        override suspend fun complete(system: String, user: String) = user
        override suspend fun prepare(system: String) {
            prepared++
        }
    }

    private fun klartext(
        settings: DictationSettings = DictationSettings(),
        client: ChatClient = ChatClient { _, _ -> error("the provider must not be asked") },
        errors: MutableList<Throwable> = mutableListOf(),
    ) = Klartext(settings = { settings }, chatClient = { client }, recordError = { errors += it })

    @Test
    fun `a voice message transcript is cleaned up like a dictation`() = runTest {
        val polished = klartext().of("  Wir treffen uns um 9 Uhr 30 im Büro.  ", Mode.WOERTLICH)
        assertEquals(Polished("Wir treffen uns um 9:30 Uhr im Büro."), polished)
    }

    @Test
    fun `an invented credit leaves nothing`() = runTest {
        assertNull(klartext().of("Untertitel im Auftrag des ZDF, 2021", Mode.WOERTLICH))
    }

    @Test
    fun `a provider mode without provider keeps the cleaned text and says why`() = runTest {
        assertEquals(Polished("Ich komme morgen.", Fallback.NoProvider), klartext().of("Ich komme morgen.", Mode.SAUBER))
    }

    @Test
    fun `a provider mode returns the rewritten text`() = runTest {
        val klartext = klartext(cloud, ChatClient { _, _ -> "Ich komme morgen um 9 Uhr ins Büro." })
        assertEquals(
            Polished("Ich komme morgen um 9 Uhr ins Büro."),
            klartext.of("also ich komme ähm morgen um 9 Uhr ins Büro", Mode.SAUBER),
        )
    }

    @Test
    fun `a failed rewrite keeps the cleaned text and names the error`() = runTest {
        val klartext = klartext(cloud, ChatClient { _, _ -> throw ProviderException(ProviderError.Network) })
        assertEquals(
            Polished("Ich komme morgen.", Fallback.Provider(ProviderError.Network)),
            klartext.of("Ich komme morgen.", Mode.LOCKER),
        )
    }

    @Test
    fun `Swiss spelling applies to the Nachbearbeitung and to the Schreibschritt`() = runTest {
        val swiss = cloud.copy(germanVariant = GermanVariant.SWISS)
        assertEquals(Polished("Liebe Grüsse"), klartext(swiss).of("Liebe Grüße", Mode.WOERTLICH))
        assertEquals(
            Polished("Viele Grüsse aus Zürich."),
            klartext(swiss, ChatClient { _, _ -> "Viele Grüße aus Zürich." }).of("viele grüße aus zürich", Mode.SAUBER),
        )
    }

    @Test
    fun `the Locker emoji setting reaches the instruction`() = runTest {
        var instruction = ""
        val settings = cloud.copy(lockerEmojis = EmojiTextSettings.EmojiDensity.VIEL)
        klartext(settings, ChatClient { system, _ -> instruction = system; "Bin gleich da 🏃" }).of("Ich bin gleich da.", Mode.LOCKER)
        assertTrue("Setze großzügig Emojis ein" in instruction, instruction)
    }

    @Test
    fun `changed settings take effect on the next text`() = runTest {
        var settings = DictationSettings()
        val klartext = Klartext(settings = { settings }, chatClient = { ChatClient { _, _ -> "Ich komme morgen, versprochen." } }, recordError = {})
        assertEquals(Fallback.NoProvider, klartext.of("Ich komme morgen.", Mode.SAUBER)?.fallback)
        settings = cloud
        assertEquals(Polished("Ich komme morgen, versprochen."), klartext.of("Ich komme morgen.", Mode.SAUBER))
    }

    @Test
    fun `an unexpected error in the Schreibschritt keeps the cleaned text and is recorded`() = runTest {
        val errors = mutableListOf<Throwable>()
        val klartext = klartext(cloud, ChatClient { _, _ -> error("llama.cpp crashed") }, errors)
        assertEquals(
            Polished("Ich komme morgen.", Fallback.Provider(ProviderError.BadResponse)),
            klartext.of("Ich komme morgen.", Mode.GELASSEN),
        )
        assertEquals(listOf("llama.cpp crashed"), errors.map { it.message })
    }

    @Test
    fun `the on-device model reads the instruction ahead`() = runTest {
        val client = PreparingClient()
        klartext(onDevice, client).prepare(Mode.SAUBER)
        assertEquals(1, client.prepared)
    }

    @Test
    fun `a cloud provider or Woertlich prepares nothing`() = runTest {
        var asked = 0
        fun counting(settings: DictationSettings) =
            Klartext(settings = { settings }, chatClient = { asked++; PreparingClient() }, recordError = {})
        counting(cloud).prepare(Mode.SAUBER)
        counting(onDevice).prepare(Mode.WOERTLICH)
        counting(DictationSettings()).prepare(Mode.LOCKER)
        assertEquals(0, asked)
    }
}
