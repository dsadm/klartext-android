package de.dsadm.klartext.stt.file

import de.dsadm.klartext.stt.SpeechRecognizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class LongAudioTranscriberTest {
    private val rate = SpeechRecognizer.SAMPLE_RATE

    /** Each sample holds its own index, so the fake recognizer can tell which range it got. */
    private fun audio(seconds: Int) = FloatArray(seconds * rate) { it.toFloat() }

    private class FakeRecognizer : SpeechRecognizer {
        val calls = mutableListOf<SampleRange>()
        override suspend fun transcribe(samples: FloatArray): String {
            val range = SampleRange(samples.first().toInt(), samples.last().toInt() + 1)
            calls += range
            return "<${range.start / 16_000}s>"
        }
    }

    private fun detector(vararg seconds: Pair<Double, Double>) = SpeechDetector { _, onProgress ->
        onProgress(0.5f)
        onProgress(1f)
        seconds.map { (from, to) -> SampleRange((from * 16_000).toInt(), (to * 16_000).toInt()) }
    }

    @Test
    fun `each speech chunk is transcribed once, in order, and the texts are joined`() = runBlocking {
        val recognizer = FakeRecognizer()
        val transcriber = LongAudioTranscriber(recognizer, detector(1.0 to 3.0, 10.0 to 12.0, 30.0 to 31.0))

        val text = transcriber.transcribe(audio(40))

        assertEquals(3, recognizer.calls.size)
        assertEquals("<0s> <9s> <29s>", text)
        // Padded a little around the detected speech.
        assertTrue(recognizer.calls[0].start < 16_000 && recognizer.calls[0].end > 3 * 16_000)
    }

    @Test
    fun `long speech reaches the recognizer in chunks of at most 25 seconds`() = runBlocking {
        val recognizer = FakeRecognizer()
        LongAudioTranscriber(recognizer, detector(0.0 to 70.0)).transcribe(audio(70))

        assertTrue(recognizer.calls.size >= 3)
        assertTrue(recognizer.calls.all { it.length <= 25 * rate }, recognizer.calls.toString())
        assertEquals(0, recognizer.calls.first().start)
        assertEquals(70 * rate, recognizer.calls.last().end)
    }

    @Test
    fun `audio without speech gives an empty text without running the recognizer`() = runBlocking {
        val recognizer = FakeRecognizer()
        val text = LongAudioTranscriber(recognizer, detector()).transcribe(audio(5))
        assertEquals("", text)
        assertEquals(0, recognizer.calls.size)
    }

    @Test
    fun `progress moves forward through the stages and ends at 1`() = runBlocking {
        val progress = mutableListOf<TranscriptionProgress>()
        LongAudioTranscriber(FakeRecognizer(), detector(1.0 to 2.0, 20.0 to 21.0))
            .transcribe(audio(30)) { progress += it }

        assertEquals(TranscriptionStage.DETECTING_SPEECH, progress.first().stage)
        assertEquals(TranscriptionStage.TRANSCRIBING, progress.last().stage)
        assertEquals(1f, progress.last().fraction)
        for (i in 1 until progress.size) {
            assertTrue(progress[i].fraction >= progress[i - 1].fraction, progress.toString())
            assertTrue(progress[i].stage >= progress[i - 1].stage, progress.toString())
        }
    }

    @Test
    fun `cancelling stops before the next chunk`() {
        var calls = 0
        val recognizer = SpeechRecognizer {
            calls++
            currentCoroutineContext().job.cancel()
            "text"
        }
        val transcriber = LongAudioTranscriber(recognizer, detector(1.0 to 2.0, 10.0 to 11.0, 20.0 to 21.0))

        assertThrows<CancellationException> {
            runBlocking { async { transcriber.transcribe(audio(30)) }.await() }
        }
        assertEquals(1, calls)
    }
}
