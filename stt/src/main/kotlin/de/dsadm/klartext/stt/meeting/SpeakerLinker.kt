package de.dsadm.klartext.stt.meeting

import kotlin.math.sqrt

/**
 * Keeps speaker numbers stable across the blocks of a long meeting. The diarization numbers the
 * voices of each block on its own; this compares each block's voices (speaker embeddings) with the
 * voices heard so far and maps them to meeting-wide speakers.
 *
 * - Best matches first; a voice joins a known speaker when the cosine similarity is at least
 *   [threshold]. Two voices of one block are different people, so they never share a speaker
 *   while a new one may still be added.
 * - Otherwise the voice becomes a new speaker, unless [maxSpeakers] are already known: then it
 *   joins the most similar one.
 * - A known speaker's voice is the mean of all voices that joined it.
 */
class SpeakerLinker(private val threshold: Float, private val maxSpeakers: Int? = null) {
    private val voices = mutableListOf<FloatArray>() // sums of normalized embeddings, one per speaker

    /** Block speaker → meeting speaker, for every voice in [blockVoices]. */
    fun link(blockVoices: Map<Int, FloatArray>): Map<Int, Int> {
        val locals = blockVoices.mapValues { normalized(it.value) }
        val known = voices.size
        val pairs = locals.flatMap { (local, voice) ->
            (0 until known).map { speaker -> Triple(local, speaker, similarity(voice, voices[speaker])) }
        }.sortedByDescending { it.third }

        val result = mutableMapOf<Int, Int>()
        val taken = mutableSetOf<Int>()
        for ((local, speaker, score) in pairs) {
            if (score < threshold) break
            if (local in result || speaker in taken) continue
            result[local] = speaker
            taken += speaker
        }
        for (local in locals.keys.sorted()) {
            if (local in result) continue
            val voice = locals.getValue(local)
            result[local] = if (maxSpeakers == null || voices.size < maxSpeakers) {
                voices += FloatArray(voice.size)
                voices.lastIndex
            } else {
                voices.indices.maxBy { similarity(voice, voices[it]) }
            }
        }
        for ((local, speaker) in result) {
            val voice = locals.getValue(local)
            val sum = voices[speaker]
            for (i in sum.indices) sum[i] += voice.getOrElse(i) { 0f }
        }
        return result
    }

    private fun normalized(v: FloatArray): FloatArray {
        val norm = sqrt(v.fold(0.0) { acc, x -> acc + x * x }).toFloat()
        return if (norm == 0f) v.copyOf() else FloatArray(v.size) { v[it] / norm }
    }

    private fun similarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in 0 until minOf(a.size, b.size)) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return if (na == 0.0 || nb == 0.0) 0f else (dot / sqrt(na * nb)).toFloat()
    }
}
