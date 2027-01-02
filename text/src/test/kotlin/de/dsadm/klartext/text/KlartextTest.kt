package de.dsadm.klartext.text

import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.ai.EmojiTextSettings
import de.dsadm.klartext.core.ai.TextImprovementSettings.TextTone
import de.dsadm.klartext.core.support.GermanVariant
import de.dsadm.klartext.core.text.WordList
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.data.Dictionary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import kotlin.coroutines.CoroutineContext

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
    fun `the Nachbearbeitung runs off the caller's thread`() = runTest {
        val threads = mutableSetOf<Thread>()
        val cpu = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = Dispatchers.Default.dispatch(context) {
                threads += Thread.currentThread()
                block.run()
            }
        }
        Klartext({ DictationSettings() }, { error("not asked") }, {}, cpu = cpu).of("Hallo Welt", Mode.WOERTLICH)
        assertTrue(threads.isNotEmpty() && Thread.currentThread() !in threads)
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
    fun `a rewrite that switches the language keeps the cleaned text`() = runTest {
        val klartext = klartext(cloud, ChatClient { _, _ -> "I just wanted to say that we will do this tomorrow." })
        assertEquals(
            Polished("Ich wollte nur sagen, dass wir das morgen machen.", Fallback.Provider(ProviderError.BadResponse)),
            klartext.of("Ich wollte nur sagen, dass wir das morgen machen.", Mode.SAUBER),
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
    fun `the Sauber tone reaches the instruction, also the one read ahead`() = runTest {
        val seen = mutableListOf<String>()
        val client = object : ChatClient {
            override suspend fun complete(system: String, user: String): String = "Ich komme morgen.".also { seen += system }
            override suspend fun prepare(system: String) {
                seen += system
            }
        }
        val klartext = klartext(onDevice.copy(sauberTone = TextTone.FORMAL), client)
        klartext.prepare(Mode.SAUBER)
        klartext.of("Ich komme morgen.", Mode.SAUBER)
        assertEquals(2, seen.size)
        assertEquals(seen[0], seen[1])
        assertTrue("formellen, professionellen Ton" in seen[0], seen[0])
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

    // Wörterbuch with the bundled word list

    private val withTerms = DictationSettings(dictionary = Dictionary(terms = listOf("Blackboat", "Claude", "HubSpot", "Reinholdt")))

    @Test
    fun `real words stay although they resemble a term`() = runTest {
        for (text in listOf(
            "Schreib es an das Black Board.",
            "Schreib es an das Blackboard.",
            "Das liegt in der Cloud.",
            "Ich glaube, das passt.",
        )) {
            assertEquals(Polished(text), klartext(withTerms).of(text, Mode.WOERTLICH))
        }
    }

    @Test
    fun `misheard names still get the spelling of the term`() = runTest {
        assertEquals(Polished("Frag mal Claude."), klartext(withTerms).of("Frag mal Clawd.", Mode.WOERTLICH))
        assertEquals(Polished("Herr Reinholdt kommt."), klartext(withTerms).of("Herr Reinhold kommt.", Mode.WOERTLICH))
    }

    @Test
    fun `same letters as the term are always corrected`() = runTest {
        assertEquals(Polished("Leg es in HubSpot ab."), klartext(withTerms).of("Leg es in Hub Spot ab.", Mode.WOERTLICH))
    }

    @Test
    fun `an unreadable word list is recorded once and the dictation still works`() = runTest {
        val errors = mutableListOf<Throwable>()
        val klartext = Klartext(
            settings = { withTerms },
            chatClient = { error("the provider must not be asked") },
            recordError = { errors += it },
            loadWords = { throw IOException("word list missing") },
        )
        assertEquals(Polished("Frag mal Claude."), klartext.of("Frag mal Clawd.", Mode.WOERTLICH))
        assertEquals(Polished("Frag mal Claude."), klartext.of("Frag mal Clawd.", Mode.WOERTLICH))
        assertEquals(listOf("word list missing"), errors.map { it.message })
    }

    @Test
    fun `the word list is loaded once, off the caller's thread, while the user still speaks`() = runTest {
        val threads = mutableListOf<Thread>()
        val klartext = Klartext(
            settings = { withTerms },
            chatClient = { error("the provider must not be asked") },
            recordError = { throw it },
            loadWords = { threads += Thread.currentThread(); WordList.of(listOf("cloud")) },
        )
        klartext.prepare(Mode.WOERTLICH)
        assertEquals(1, threads.size)
        assertEquals(Polished("Die Cloud."), klartext.of("Die Cloud.", Mode.WOERTLICH))
        assertEquals(1, threads.size)
        assertNotSame(Thread.currentThread(), threads.single())
    }

    @Test
    fun `without terms the word list is not loaded`() = runTest {
        val klartext = Klartext(
            settings = { DictationSettings() },
            chatClient = { error("the provider must not be asked") },
            recordError = { throw it },
            loadWords = { error("not needed") },
        )
        klartext.prepare(Mode.WOERTLICH)
        assertEquals(Polished("Die Cloud."), klartext.of("Die Cloud.", Mode.WOERTLICH))
    }
}
