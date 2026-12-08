package de.dsadm.klartext.stt.file

/** Half-open range of sample indices: [start] inclusive, [end] exclusive. */
data class SampleRange(val start: Int, val end: Int) {
    val length: Int get() = end - start
}

/**
 * Turns detected speech into the pieces the recognizer gets to see.
 *
 * - Speech separated by short pauses (≤ [mergeGapSamples]) is combined, so the recognizer gets
 *   whole sentences with context instead of single words.
 * - No chunk is longer than [maxSamples]; speech that is longer anyway (no pause found) is cut into
 *   even pieces.
 * - Each chunk gets up to [paddingSamples] of audio on both sides so word edges are not clipped,
 *   but never more than half of the pause to its neighbour, so no audio is transcribed twice.
 *
 * The result is sorted, disjoint and covers all input speech.
 */
class SegmentPlanner(
    private val maxSamples: Int,
    private val paddingSamples: Int,
    private val mergeGapSamples: Int,
) {
    init {
        require(paddingSamples >= 0 && maxSamples > 2 * paddingSamples) { "maxSamples must exceed twice the padding" }
    }

    /** Longest span of actual speech per chunk, leaving room for padding on both sides. */
    private val core = maxSamples - 2 * paddingSamples

    fun plan(speech: List<SampleRange>, totalSamples: Int): List<SampleRange> {
        val cores = mergeNearby(splitLong(union(speech, totalSamples)))
        return cores.mapIndexed { i, range ->
            val previousEnd = if (i > 0) cores[i - 1].end else null
            val nextStart = if (i < cores.lastIndex) cores[i + 1].start else null
            var start = maxOf(0, range.start - paddingSamples)
            var end = minOf(totalSamples, range.end + paddingSamples)
            if (previousEnd != null) start = maxOf(start, previousEnd + (range.start - previousEnd) / 2)
            if (nextStart != null) end = minOf(end, range.end + (nextStart - range.end) / 2)
            SampleRange(start, end)
        }
    }

    /** Sorted, clamped, non-empty and non-overlapping. */
    private fun union(speech: List<SampleRange>, total: Int): List<SampleRange> {
        val result = mutableListOf<SampleRange>()
        speech.map { SampleRange(it.start.coerceIn(0, total), it.end.coerceIn(0, total)) }
            .filter { it.length > 0 }
            .sortedBy { it.start }
            .forEach { range ->
                val last = result.lastOrNull()
                if (last != null && range.start <= last.end) {
                    result[result.lastIndex] = SampleRange(last.start, maxOf(last.end, range.end))
                } else {
                    result += range
                }
            }
        return result
    }

    private fun splitLong(ranges: List<SampleRange>): List<SampleRange> = ranges.flatMap { range ->
        if (range.length <= core) return@flatMap listOf(range)
        val pieces = (range.length + core - 1) / core
        List(pieces) { i ->
            SampleRange(
                range.start + (range.length.toLong() * i / pieces).toInt(),
                range.start + (range.length.toLong() * (i + 1) / pieces).toInt(),
            )
        }
    }

    private fun mergeNearby(ranges: List<SampleRange>): List<SampleRange> {
        val result = mutableListOf<SampleRange>()
        for (range in ranges) {
            val last = result.lastOrNull()
            if (last != null && range.start - last.end <= mergeGapSamples && range.end - last.start <= core) {
                result[result.lastIndex] = SampleRange(last.start, range.end)
            } else {
                result += range
            }
        }
        return result
    }
}
