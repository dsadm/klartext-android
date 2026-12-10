package de.dsadm.klartext.stt.meeting

import de.dsadm.klartext.stt.SpeechRecognizer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.roundToInt

/** Finds who speaks when in a stretch of 16 kHz mono audio. */
fun interface SpeakerDiarizer {
    /**
     * Segments in seconds from the start of [samples], with speakers numbered within this call.
     * [speakers] fixes the number of speakers; null finds it by itself.
     */
    suspend fun diarize(samples: FloatArray, speakers: Int?, onProgress: (Float) -> Unit): List<SpeakerSegment>
}

/** Turns a voice (16 kHz mono) into a speaker embedding; similar voices give similar vectors. */
fun interface VoiceEmbedder {
    suspend fun embed(samples: FloatArray): FloatArray
}

/** The steps of transcribing a meeting; both repeat for every block. */
enum class MeetingStage { SPEAKERS, TRANSCRIBING }

/** [fraction] runs from 0 to 1 over the whole meeting. */
data class MeetingProgress(val stage: MeetingStage, val fraction: Float)

/**
 * Meeting audio → speaker turns, in blocks of [blockSamples] so memory stays flat however long the
 * meeting is: one reused buffer (a 10-minute block is ~38 MB as floats; a whole 3-hour meeting
 * would be ~690 MB) plus the short carry-over at a cut.
 *
 * Per block: cut at the quietest moment near the block end (rest goes into the next block), find
 * the speakers, map them to meeting-wide speakers by their voices ([SpeakerLinker]), cut the speech
 * into one-speaker pieces ([SpeakerPiecePlanner]) and transcribe them. At the end
 * [SpeakerTurns.assign] puts text and speakers together. The diarizer always gets the whole buffer;
 * behind the valid audio it is silence (zeros), so nothing is copied.
 *
 * A meeting that fits in one block is diarized in one go, with the chosen number of speakers and
 * without voice comparison. Cancellation is checked between pieces.
 */
class MeetingTranscriptionPipeline(
    private val recognizer: SpeechRecognizer,
    private val diarizer: SpeakerDiarizer,
    private val embedder: VoiceEmbedder,
    private val blockSamples: Int = BLOCK_SECONDS * RATE,
    private val cutSearchSamples: Int = CUT_SEARCH_SECONDS * RATE,
    private val cutWindowSamples: Int = RATE / 10,
    private val planner: SpeakerPiecePlanner = defaultPlanner(),
    private val linkThreshold: Float = LINK_THRESHOLD,
) {
    init {
        require(cutSearchSamples > 0 && 2 * cutSearchSamples <= blockSamples)
    }

    /**
     * [next] hands out the meeting audio (PCM16) chunk by chunk and null at the end.
     * [totalSamples] sizes the buffer for short meetings and drives the progress.
     */
    suspend fun run(
        next: () -> ShortArray?,
        totalSamples: Long,
        speakers: Int?,
        onProgress: (MeetingProgress) -> Unit,
    ): List<SpeakerTurn> {
        val linker = SpeakerLinker(linkThreshold, maxSpeakers = speakers)
        val segments = mutableListOf<SpeakerSegment>()
        val pieces = mutableListOf<TimedText>()
        val total = totalSamples.coerceAtLeast(1).toDouble()
        var reported = 0f
        fun report(stage: MeetingStage, done: Long, blockLength: Int, withinBlock: Float) {
            val fraction = ((done + blockLength * withinBlock.coerceIn(0f, 1f)) / total).toFloat().coerceIn(0f, 1f)
            reported = maxOf(reported, fraction)
            onProgress(MeetingProgress(stage, reported))
        }

        /** [block] holds [length] samples of audio from [offset] on, then zeros. */
        suspend fun process(block: FloatArray, length: Int, offset: Long, oneBlock: Boolean) {
            currentCoroutineContext().ensureActive()
            report(MeetingStage.SPEAKERS, offset, length, 0f)
            val found = diarizer.diarize(block, if (oneBlock) speakers else null) {
                report(MeetingStage.SPEAKERS, offset, length, it * DIARIZE_SHARE)
            }
            currentCoroutineContext().ensureActive()
            report(MeetingStage.TRANSCRIBING, offset, length, DIARIZE_SHARE)
            // Only what lies in the valid audio counts; a speaker left with nothing is dropped.
            val ranges = found.map {
                SpeakerRange(
                    (it.start * RATE).roundToInt().coerceIn(0, length),
                    (it.end * RATE).roundToInt().coerceIn(0, length),
                    it.speaker,
                )
            }.filter { it.length > 0 }
            if (ranges.isEmpty()) return
            val meetingSpeaker: Map<Int, Int> = if (oneBlock) {
                ranges.associate { it.speaker to it.speaker }
            } else {
                linker.link(ranges.map { it.speaker }.distinct().associateWith { embedder.embed(voiceOf(block, ranges, it)) })
            }
            val start = offset.toDouble() / RATE
            val linked = ranges.map { it.copy(speaker = meetingSpeaker.getValue(it.speaker)) }
            linked.forEach { segments += SpeakerSegment(start + it.start.toDouble() / RATE, start + it.end.toDouble() / RATE, it.speaker) }

            val planned = planner.plan(linked, length)
            val planTotal = planned.sumOf { it.length.toLong() }.coerceAtLeast(1)
            var planDone = 0L
            for (piece in planned) {
                currentCoroutineContext().ensureActive()
                val text = recognizer.transcribe(block.copyOfRange(piece.start, piece.end))
                pieces += TimedText(start + piece.start.toDouble() / RATE, start + piece.end.toDouble() / RATE, text)
                planDone += piece.length
                report(MeetingStage.TRANSCRIBING, offset, length, DIARIZE_SHARE + (1 - DIARIZE_SHARE) * planDone / planTotal)
            }
        }

        // A short meeting gets a buffer just big enough (plus a second of slack for the estimate).
        val size = (totalSamples + RATE).coerceIn(2L * cutSearchSamples, blockSamples.toLong()).toInt()
        val buffer = FloatArray(size)
        var filled = 0
        var offset = 0L
        while (true) {
            val chunk = next() ?: break
            var from = 0
            while (from < chunk.size) {
                val n = minOf(chunk.size - from, size - filled)
                for (i in 0 until n) buffer[filled + i] = chunk[from + i] / 32768f
                filled += n
                from += n
                if (filled == size) {
                    val cut = QuietCut.find(buffer, size - cutSearchSamples, size, cutWindowSamples).coerceIn(1, size)
                    val carry = buffer.copyOfRange(cut, size)
                    buffer.fill(0f, cut, size)
                    process(buffer, cut, offset, oneBlock = false)
                    offset += cut
                    carry.copyInto(buffer)
                    filled = carry.size
                }
            }
        }
        if (filled > 0) {
            buffer.fill(0f, filled, size)
            process(buffer, filled, offset, oneBlock = offset == 0L)
        }
        currentCoroutineContext().ensureActive()
        onProgress(MeetingProgress(MeetingStage.TRANSCRIBING, 1f))
        return SpeakerTurns.assign(segments, pieces)
    }

    /** Up to [VOICE_SECONDS] of one speaker, longest stretches first: enough for a stable embedding. [ranges] lie within [block]. */
    private fun voiceOf(block: FloatArray, ranges: List<SpeakerRange>, speaker: Int): FloatArray {
        val limit = VOICE_SECONDS * RATE
        val own = ranges.filter { it.speaker == speaker }.sortedByDescending { it.length }
        val out = FloatArray(minOf(limit, own.sumOf { it.length }))
        var pos = 0
        for (range in own) {
            if (pos >= out.size) break
            val n = minOf(range.length, out.size - pos)
            System.arraycopy(block, range.start, out, pos, n)
            pos += n
        }
        return out
    }

    companion object {
        private const val RATE = SpeechRecognizer.SAMPLE_RATE
        const val BLOCK_SECONDS = 10 * 60
        private const val CUT_SEARCH_SECONDS = 5
        private const val VOICE_SECONDS = 30
        /** Cosine similarity at which a block's voice counts as an already known speaker. */
        const val LINK_THRESHOLD = 0.5f
        /** Share of a block's time spent finding speakers (the rest is transcribing). */
        private const val DIARIZE_SHARE = 0.3f

        /** Pieces like the long-audio path: at most 25 s, 250 ms padding, pauses up to 1 s bridged. */
        fun defaultPlanner() = SpeakerPiecePlanner(
            maxSamples = 25 * RATE,
            paddingSamples = RATE / 4,
            mergeGapSamples = RATE,
        )
    }
}
