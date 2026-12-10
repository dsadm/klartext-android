package de.dsadm.klartext.stt.meeting

/** Half-open range of sample indices said by [speaker]. */
data class SpeakerRange(val start: Int, val end: Int, val speaker: Int) {
    val length: Int get() = end - start
}

/**
 * Turns diarized speech into the pieces the recognizer transcribes, one speaker per piece, so a
 * speaker change never lands in the middle of a piece. Like [de.dsadm.klartext.stt.file.SegmentPlanner],
 * but aware of who speaks:
 *
 * - Overlapping speech stays with whoever started first; the other speaker begins where that ends.
 *   (One recognizer pass can't separate two voices; transcribing the overlap twice would repeat words.)
 * - Pauses up to [mergeGapSamples] are bridged within one speaker, never across a speaker change.
 * - No piece is longer than [maxSamples]; longer speech is cut into even parts.
 * - Each piece gets up to [paddingSamples] on both sides, but never more than half of the pause to its
 *   neighbour, so no audio is transcribed twice.
 *
 * The result is sorted and disjoint.
 */
class SpeakerPiecePlanner(
    private val maxSamples: Int,
    private val paddingSamples: Int,
    private val mergeGapSamples: Int,
) {
    init {
        require(paddingSamples >= 0 && maxSamples > 2 * paddingSamples) { "maxSamples must exceed twice the padding" }
    }

    private val core = maxSamples - 2 * paddingSamples

    fun plan(segments: List<SpeakerRange>, totalSamples: Int): List<SpeakerRange> {
        val cores = bridge(split(flatten(segments, totalSamples)))
        return cores.mapIndexed { i, range ->
            var start = maxOf(0, range.start - paddingSamples)
            var end = minOf(totalSamples, range.end + paddingSamples)
            if (i > 0) {
                val previousEnd = cores[i - 1].end
                start = maxOf(start, previousEnd + (range.start - previousEnd) / 2)
            }
            if (i < cores.lastIndex) {
                val nextStart = cores[i + 1].start
                end = minOf(end, range.end + (nextStart - range.end) / 2)
            }
            SpeakerRange(start, end, range.speaker)
        }
    }

    /** Clamped, sorted, non-overlapping; overlaps go to the earlier speaker. */
    private fun flatten(segments: List<SpeakerRange>, total: Int): List<SpeakerRange> {
        val result = mutableListOf<SpeakerRange>()
        segments.map { SpeakerRange(it.start.coerceIn(0, total), it.end.coerceIn(0, total), it.speaker) }
            .filter { it.length > 0 }
            .sortedWith(compareBy<SpeakerRange> { it.start }.thenByDescending { it.end })
            .forEach { range ->
                val last = result.lastOrNull()
                when {
                    last == null || range.start >= last.end -> {
                        if (last != null && last.speaker == range.speaker && range.start == last.end) {
                            result[result.lastIndex] = last.copy(end = range.end)
                        } else {
                            result += range
                        }
                    }
                    range.end <= last.end -> Unit // inside the current speech
                    range.speaker == last.speaker -> result[result.lastIndex] = last.copy(end = range.end)
                    else -> result += range.copy(start = last.end)
                }
            }
        return result
    }

    private fun split(ranges: List<SpeakerRange>): List<SpeakerRange> = ranges.flatMap { range ->
        if (range.length <= core) return@flatMap listOf(range)
        val pieces = (range.length + core - 1) / core
        List(pieces) { i ->
            SpeakerRange(
                range.start + (range.length.toLong() * i / pieces).toInt(),
                range.start + (range.length.toLong() * (i + 1) / pieces).toInt(),
                range.speaker,
            )
        }
    }

    private fun bridge(ranges: List<SpeakerRange>): List<SpeakerRange> {
        val result = mutableListOf<SpeakerRange>()
        for (range in ranges) {
            val last = result.lastOrNull()
            if (last != null && last.speaker == range.speaker && range.start - last.end <= mergeGapSamples &&
                range.end - last.start <= core
            ) {
                result[result.lastIndex] = last.copy(end = range.end)
            } else {
                result += range
            }
        }
        return result
    }
}
