package de.dsadm.klartext.ime

import de.dsadm.klartext.ime.DictationPipeline.Result
import de.dsadm.klartext.core.text.TermReplacement
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.data.Dictionary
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

    @Test
    fun `recognised speech is inserted`() = runTest {
        val pipeline = DictationPipeline(recognizer = { "  Hallo Welt  " })
        assertEquals(Result.Insert("Hallo Welt"), pipeline.run(speech, before = "", after = ""))
    }

    @Test
    fun `nothing recognised inserts nothing`() = runTest {
        val pipeline = DictationPipeline(recognizer = { "   " })
        assertEquals(Result.NothingHeard, pipeline.run(speech, before = "", after = ""))
    }

    @Test
    fun `a recogniser failure is reported, not thrown`() = runTest {
        val pipeline = DictationPipeline(recognizer = { error("onnx crashed") })
        assertEquals(Result.RecognitionFailed, pipeline.run(speech, before = "", after = ""))
    }

    @Test
    fun `a short silent recording never reaches the recogniser`() = runTest {
        var asked = false
        val pipeline = DictationPipeline(recognizer = { asked = true; "Untertitel im Auftrag des ZDF, 2021" })
        assertEquals(Result.NothingHeard, pipeline.run(silence, before = "", after = ""))
        assertFalse(asked)
    }

    @Test
    fun `an invented credit is dropped`() = runTest {
        val pipeline = DictationPipeline(recognizer = { "Untertitel im Auftrag des ZDF, 2021" })
        assertEquals(Result.NothingHeard, pipeline.run(speech, before = "", after = ""))
    }

    @Test
    fun `spoken times are written as digits`() = runTest {
        val pipeline = DictationPipeline(recognizer = { "Wir treffen uns um 9 Uhr 30 im Büro." })
        assertEquals(Result.Insert("Wir treffen uns um 9:30 Uhr im Büro."), pipeline.run(speech, before = "", after = ""))
    }

    @Test
    fun `text is fitted to the words around the cursor`() = runTest {
        val pipeline = DictationPipeline(recognizer = { "Und dann los." })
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
        val pipeline = DictationPipeline(recognizer = { "Die Kontakte liegen in Hub Spot, mfg" }, settings = settings)
        assertEquals(
            Result.Insert("Die Kontakte liegen in HubSpot, Mit freundlichen Grüßen"),
            pipeline.run(speech, before = "", after = ""),
        )
    }
}
