package de.dsadm.klartext.ime

import de.dsadm.klartext.ime.DictationPipeline.Result
import de.dsadm.klartext.stt.SpeechRecognizer
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DictationPipelineTest {
    private val oneSecond = FloatArray(16_000) { 0.2f }

    @Test
    fun `recognised speech is inserted`() = runTest {
        val pipeline = DictationPipeline(recognizer = { "  Hallo Welt  " })
        assertEquals(Result.Insert("Hallo Welt"), pipeline.run(oneSecond, before = "", after = ""))
    }

    @Test
    fun `nothing recognised inserts nothing`() = runTest {
        val pipeline = DictationPipeline(recognizer = { "   " })
        assertEquals(Result.NothingHeard, pipeline.run(oneSecond, before = "", after = ""))
    }

    @Test
    fun `a recogniser failure is reported, not thrown`() = runTest {
        val pipeline = DictationPipeline(recognizer = { error("onnx crashed") })
        assertEquals(Result.RecognitionFailed, pipeline.run(oneSecond, before = "", after = ""))
    }
}
