package de.dsadm.klartext.ime

import de.dsadm.klartext.ime.DictationPipeline.Result
import de.dsadm.klartext.ai.ChatClient
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderException
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.text.TermReplacement
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.data.Dictionary
import de.dsadm.klartext.stt.SpeechRecognizer
import de.dsadm.klartext.text.Fallback
import de.dsadm.klartext.text.Klartext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.sin

class DictationPipelineTest {
    /** One second of a clearly voiced 220 Hz tone at about -10 dBFS. */
    private val speech = FloatArray(16_000) { (0.3 * sin(2 * PI * 220 * it / 16_000)).toFloat() }
    private val silence = FloatArray(16_000)
    private val cloud = DictationSettings(provider = ProviderConfig(ProviderKind.OPENAI))

    private fun pipeline(
        recognizer: SpeechRecognizer,
        settings: DictationSettings = DictationSettings(),
        client: ChatClient = ChatClient { _, _ -> error("the provider must not be asked") },
    ) = DictationPipeline(recognizer, Klartext(settings = { settings }, chatClient = { client }, recordError = { throw it }))

    @Test
    fun `recognised speech is inserted`() = runTest {
        val pipeline = pipeline(recognizer = { "  Hallo Welt  " })
        assertEquals(Result.Insert("Hallo Welt"), pipeline.run(speech, before = "", after = ""))
    }

    @Test
    fun `nothing recognised inserts nothing`() = runTest {
        val pipeline = pipeline(recognizer = { "   " })
        assertEquals(Result.NothingHeard, pipeline.run(speech, before = "", after = ""))
    }

    @Test
    fun `a recogniser failure is reported, not thrown`() = runTest {
        val pipeline = pipeline(recognizer = { error("onnx crashed") })
        assertEquals(Result.RecognitionFailed, pipeline.run(speech, before = "", after = ""))
    }

    @Test
    fun `a short silent recording never reaches the recogniser`() = runTest {
        var asked = false
        val pipeline = pipeline(recognizer = { asked = true; "Untertitel im Auftrag des ZDF, 2021" })
        assertEquals(Result.NothingHeard, pipeline.run(silence, before = "", after = ""))
        assertFalse(asked)
    }

    @Test
    fun `an invented credit is dropped`() = runTest {
        val pipeline = pipeline(recognizer = { "Untertitel im Auftrag des ZDF, 2021" })
        assertEquals(Result.NothingHeard, pipeline.run(speech, before = "", after = ""))
    }

    @Test
    fun `spoken times are written as digits`() = runTest {
        val pipeline = pipeline(recognizer = { "Wir treffen uns um 9 Uhr 30 im Büro." })
        assertEquals(Result.Insert("Wir treffen uns um 9:30 Uhr im Büro."), pipeline.run(speech, before = "", after = ""))
    }

    @Test
    fun `text is fitted to the words around the cursor`() = runTest {
        val pipeline = pipeline(recognizer = { "Und dann los." })
        assertEquals(Result.Insert(" und dann los."), pipeline.run(speech, before = "Wir starten", after = ""))
    }

    @Test
    fun `the user's dictionary is applied`() = runTest {
        val settings = DictationSettings(
            dictionary = Dictionary(
                terms = listOf("HubSpot"),
                replacements = listOf(TermReplacement(spoken = "mfg", written = "Mit freundlichen Grüßen")),
            ),
        )
        val pipeline = pipeline(recognizer = { "Die Kontakte liegen in Hub Spot, mfg" }, settings = settings)
        assertEquals(
            Result.Insert("Die Kontakte liegen in HubSpot, Mit freundlichen Grüßen"),
            pipeline.run(speech, before = "", after = ""),
        )
    }

    @Test
    fun `Sauber inserts the provider's rewrite`() = runTest {
        val pipeline = pipeline(recognizer = { "also ich komme ähm morgen um 9 Uhr ins Büro" }, settings = cloud, client = ChatClient { _, _ -> "Ich komme morgen um 9 Uhr ins Büro." })
        assertEquals(
            Result.Insert("Ich komme morgen um 9 Uhr ins Büro."),
            pipeline.run(speech, before = "", after = "", mode = Mode.SAUBER),
        )
    }

    @Test
    fun `a failing provider falls back to the verbatim text and says why`() = runTest {
        val pipeline = pipeline(recognizer = { "Ich komme morgen." }, settings = cloud, client = ChatClient { _, _ -> throw ProviderException(ProviderError.RateLimited) })
        assertEquals(
            Result.Insert("Ich komme morgen.", fallback = Fallback.Provider(ProviderError.RateLimited)),
            pipeline.run(speech, before = "", after = "", mode = Mode.GELASSEN),
        )
    }

    @Test
    fun `without a provider the AI modes insert the verbatim text and say why`() = runTest {
        val pipeline = pipeline(recognizer = { "Ich komme morgen." })
        assertEquals(
            Result.Insert("Ich komme morgen.", fallback = Fallback.NoProvider),
            pipeline.run(speech, before = "", after = "", mode = Mode.LOCKER),
        )
    }

    @Test
    fun `Woertlich never calls the provider`() = runTest {
        var called = false
        val pipeline = pipeline(recognizer = { "Ich komme morgen." }, settings = cloud, client = ChatClient { _, _ -> called = true; "anders" })
        assertEquals(Result.Insert("Ich komme morgen."), pipeline.run(speech, before = "", after = "", mode = Mode.WOERTLICH))
        assertFalse(called)
    }
}
