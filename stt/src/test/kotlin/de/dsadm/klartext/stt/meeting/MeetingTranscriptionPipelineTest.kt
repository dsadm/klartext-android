package de.dsadm.klartext.stt.meeting

import de.dsadm.klartext.stt.SpeechRecognizer
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * The whole meeting path with fakes: the "audio" encodes who speaks by its level
 * (1000 = Anna, 2000 = Ben, 0 = pause), so diarizer, voice embedder and recognizer can tell.
 */
class MeetingTranscriptionPipelineTest {
    private val rate = SpeechRecognizer.SAMPLE_RATE

    private fun audio(vararg parts: Pair<Double, Short>): ShortArray {
        val out = mutableListOf<Short>()
        for ((seconds, level) in parts) repeat((seconds * rate).toInt()) { out += level }
        return out.toShortArray()
    }

    /** Hands the audio out in chunks, like the encrypted file does. */
    private fun source(samples: ShortArray, chunk: Int = 4_000): () -> ShortArray? {
        var pos = 0
        return {
            if (pos >= samples.size) {
                null
            } else {
                val end = minOf(samples.size, pos + chunk)
                samples.copyOfRange(pos, end).also { pos = end }
            }
        }
    }

    private fun levelOf(sample: Float) = (abs(sample) * 32768f + 0.5f).toInt()

    /** Numbers the voices of each block in the order they appear, as a real diarizer would. */
    private inner class FakeDiarizer : SpeakerDiarizer {
        val requested = mutableListOf<Int?>()
        override suspend fun diarize(samples: FloatArray, speakers: Int?, onProgress: (Float) -> Unit): List<SpeakerSegment> {
            requested += speakers
            val local = mutableMapOf<Int, Int>()
            val segments = mutableListOf<SpeakerSegment>()
            var i = 0
            while (i < samples.size) {
                val level = levelOf(samples[i])
                if (level == 0) { i++; continue }
                var end = i
                while (end < samples.size && levelOf(samples[end]) == level) end++
                segments += SpeakerSegment(i.toDouble() / rate, end.toDouble() / rate, local.getOrPut(level) { local.size })
                i = end
            }
            onProgress(1f)
            return segments
        }
    }

    private val embedder = VoiceEmbedder { samples ->
        when (levelOf(samples.maxBy { abs(it) })) {
            1000 -> floatArrayOf(1f, 0f)
            else -> floatArrayOf(0f, 1f)
        }
    }

    private val recognizer = SpeechRecognizer { samples ->
        val levels = samples.map(::levelOf).filter { it != 0 }
        when {
            levels.isEmpty() -> ""
            levels.count { it == 1000 } >= levels.count { it == 2000 } -> "Anna."
            else -> "Ben."
        }
    }

    private fun pipeline(diarizer: SpeakerDiarizer, embedder: VoiceEmbedder = this.embedder) = MeetingTranscriptionPipeline(
        recognizer = recognizer,
        diarizer = diarizer,
        embedder = embedder,
        blockSamples = rate, // one second per block
        cutSearchSamples = rate / 10,
        cutWindowSamples = rate / 50,
    )

    @Test
    fun `a long meeting keeps its speakers across blocks`() = runBlocking {
        val samples = audio(
            0.5 to 1000, 0.1 to 0, 0.32 to 2000, 0.06 to 0, // first block ends in this pause
            0.52 to 1000, 0.1 to 0, 0.4 to 2000, // Ben talks on into the third block
        )
        val diarizer = FakeDiarizer()
        val turns = pipeline(diarizer).run(source(samples), samples.size.toLong(), speakers = 2) {}
        assertEquals(
            listOf(SpeakerTurn(0, "Anna."), SpeakerTurn(1, "Ben."), SpeakerTurn(0, "Anna."), SpeakerTurn(1, "Ben. Ben.")),
            turns,
        )
        // With several blocks each one clusters freely; the linker holds the number of speakers.
        assertTrue(diarizer.requested.size >= 2)
        assertTrue(diarizer.requested.all { it == null })
    }

    @Test
    fun `a short meeting is one block and gets the chosen number of speakers`() = runBlocking {
        val samples = audio(0.3 to 1000, 0.1 to 0, 0.3 to 2000)
        val diarizer = FakeDiarizer()
        val noEmbeddings = VoiceEmbedder { error("not needed for one block") }
        val turns = pipeline(diarizer, noEmbeddings).run(source(samples), samples.size.toLong(), speakers = 3) {}
        assertEquals(listOf(SpeakerTurn(0, "Anna."), SpeakerTurn(1, "Ben.")), turns)
        assertEquals(listOf<Int?>(3), diarizer.requested)
    }

    @Test
    fun `speakers with only empty or out-of-range segments are ignored`() = runBlocking {
        val samples = audio(0.5 to 1000, 0.1 to 0, 0.32 to 2000, 0.06 to 0, 0.52 to 1000, 0.1 to 0, 0.4 to 2000)
        val real = FakeDiarizer()
        val noisy = SpeakerDiarizer { block, speakers, onProgress ->
            real.diarize(block, speakers, onProgress) +
                SpeakerSegment(0.2, 0.2, 7) + // zero length
                SpeakerSegment(50.0, 60.0, 8) + // after the end of the block
                SpeakerSegment(-3.0, -1.0, 9) // before its start
        }
        val turns = pipeline(noisy).run(source(samples), samples.size.toLong(), speakers = null) {}
        assertEquals(
            listOf(SpeakerTurn(0, "Anna."), SpeakerTurn(1, "Ben."), SpeakerTurn(0, "Anna."), SpeakerTurn(1, "Ben. Ben.")),
            turns,
        )
    }

    @Test
    fun `a short meeting with a bogus speaker still works`() = runBlocking {
        val samples = audio(0.3 to 1000, 0.1 to 0, 0.3 to 2000)
        val real = FakeDiarizer()
        val noisy = SpeakerDiarizer { block, speakers, onProgress ->
            real.diarize(block, speakers, onProgress) + SpeakerSegment(0.5, 0.5, 5)
        }
        val turns = pipeline(noisy).run(source(samples), samples.size.toLong(), speakers = null) {}
        assertEquals(listOf(SpeakerTurn(0, "Anna."), SpeakerTurn(1, "Ben.")), turns)
    }

    @Test
    fun `silence gives no turns`() = runBlocking {
        val samples = audio(2.5 to 0)
        assertEquals(emptyList<SpeakerTurn>(), pipeline(FakeDiarizer()).run(source(samples), samples.size.toLong(), null) {})
    }

    @Test
    fun `progress only grows and ends complete`() = runBlocking {
        val samples = audio(0.5 to 1000, 0.1 to 0, 0.32 to 2000, 0.06 to 0, 0.52 to 1000, 0.1 to 0, 0.4 to 2000)
        val seen = mutableListOf<MeetingProgress>()
        pipeline(FakeDiarizer()).run(source(samples), samples.size.toLong(), null) { seen += it }
        assertTrue(seen.zipWithNext().all { (a, b) -> b.fraction >= a.fraction })
        assertEquals(1f, seen.last().fraction)
        assertTrue(seen.any { it.stage == MeetingStage.SPEAKERS } && seen.any { it.stage == MeetingStage.TRANSCRIBING })
    }
}
