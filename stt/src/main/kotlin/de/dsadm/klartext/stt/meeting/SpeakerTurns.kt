package de.dsadm.klartext.stt.meeting

import de.dsadm.klartext.stt.file.TranscriptJoiner

/** Someone speaking from [start] to [end] (seconds into the meeting), as found by the diarization. */
data class SpeakerSegment(val start: Double, val end: Double, val speaker: Int)

/** Text the recognizer produced for the audio from [start] to [end] (seconds into the meeting). */
data class TimedText(val start: Double, val end: Double, val text: String)

/** One stretch of the transcript said by [speaker] (0-based, numbered in order of first appearance). */
data class SpeakerTurn(val speaker: Int, val text: String)

/** Puts recognized text and diarized speakers together into the turns of a transcript. */
object SpeakerTurns {
    /**
     * Each piece of text goes to the speaker who talks longest during it (overlapping segments
     * count for each of their speakers). A piece in a pause between speakers goes to the nearest
     * one. Consecutive pieces of one speaker become one turn; empty pieces are dropped. Speakers
     * are numbered again in the order they first speak, so the first voice is always speaker 0.
     */
    fun assign(segments: List<SpeakerSegment>, pieces: List<TimedText>): List<SpeakerTurn> {
        val turns = pieces
            .filter { it.text.isNotBlank() }
            .sortedBy { it.start }
            .map { SpeakerTurn(speakerOf(it, segments), it.text) }
        return merge(turns)
    }

    /**
     * Joins neighbouring turns of the same speaker, drops empty ones and numbers the speakers
     * again by first appearance (a speaker may have lost all their text, e.g. to clean-up).
     */
    fun merge(turns: List<SpeakerTurn>): List<SpeakerTurn> {
        val numbers = mutableMapOf<Int, Int>()
        val result = mutableListOf<Pair<Int, MutableList<String>>>()
        for (turn in turns) {
            if (turn.text.isBlank()) continue
            val speaker = numbers.getOrPut(turn.speaker) { numbers.size }
            val last = result.lastOrNull()
            if (last != null && last.first == speaker) last.second += turn.text else result += speaker to mutableListOf(turn.text)
        }
        return result.map { (speaker, texts) -> SpeakerTurn(speaker, TranscriptJoiner.join(texts)) }
    }

    private fun speakerOf(piece: TimedText, segments: List<SpeakerSegment>): Int {
        if (segments.isEmpty()) return 0
        val talk = mutableMapOf<Int, Double>()
        for (segment in segments) {
            val overlap = minOf(piece.end, segment.end) - maxOf(piece.start, segment.start)
            if (overlap > 0) talk[segment.speaker] = (talk[segment.speaker] ?: 0.0) + overlap
        }
        // Ties go to whoever has the earliest segment in the list (maxBy keeps the first maximum).
        talk.maxByOrNull { it.value }?.let { return it.key }
        return segments.minBy { distance(piece, it) }.speaker
    }

    private fun distance(piece: TimedText, segment: SpeakerSegment): Double = when {
        segment.end <= piece.start -> piece.start - segment.end
        segment.start >= piece.end -> segment.start - piece.end
        else -> 0.0
    }
}
