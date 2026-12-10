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
 * - An unusable voice (all zeros or not finite, e.g. too little audio for an embedding) can't be
 *   compared. It goes to one "unknown" speaker that is kept for the whole meeting, never to a new
 *   speaker per block, and it never changes what a known speaker sounds like. When no speaker may
 *   be added any more, it joins the first one not talking in this block.
 */
class SpeakerLinker(private val threshold: Float, private val maxSpeakers: Int? = null) {
    /** One entry per meeting speaker: sum of normalized embeddings, null for the unknown speaker. */
    private val voices = mutableListOf<FloatArray?>()
    private var unknown: Int? = null

    private val room: Boolean get() = maxSpeakers == null || voices.size < maxSpeakers

    /** Block speaker → meeting speaker, for every voice in [blockVoices]. */
    fun link(blockVoices: Map<Int, FloatArray>): Map<Int, Int> {
        val usable = blockVoices.mapValues { normalized(it.value) }.filterValues { it != null }.mapValues { it.value!! }
        val pairs = usable.flatMap { (local, voice) ->
            voices.indices.mapNotNull { speaker -> voices[speaker]?.let { Triple(local, speaker, similarity(voice, it)) } }
        }.sortedByDescending { it.third }

        val result = mutableMapOf<Int, Int>()
        val taken = mutableSetOf<Int>()
        for ((local, speaker, score) in pairs) {
            if (score < threshold) break
            if (local in result || speaker in taken) continue
            result[local] = speaker
            taken += speaker
        }
        for (local in usable.keys.sorted()) {
            if (local in result) continue
            val voice = usable.getValue(local)
            val known = voices.indices.filter { voices[it] != null }
            val speaker = if (room || known.isEmpty()) {
                voices += FloatArray(voice.size)
                voices.lastIndex
            } else {
                known.maxBy { similarity(voice, voices[it]!!) }
            }
            result[local] = speaker
            taken += speaker
        }
        for ((local, speaker) in result) {
            val sum = voices[speaker] ?: continue
            val voice = usable.getValue(local)
            for (i in sum.indices) sum[i] += voice.getOrElse(i) { 0f }
        }
        for (local in blockVoices.keys.sorted()) {
            if (local in usable) continue
            result[local] = unknownSpeaker(taken)
        }
        return result
    }

    private fun unknownSpeaker(taken: Set<Int>): Int {
        unknown?.let { return it }
        if (room || voices.isEmpty()) {
            voices += null
            return voices.lastIndex.also { unknown = it }
        }
        // All speakers are known; not remembered as "unknown", so a later block decides again.
        return voices.indices.firstOrNull { it !in taken } ?: 0
    }

    /** Unit length, or null when the voice can't be compared. */
    private fun normalized(v: FloatArray): FloatArray? {
        if (v.isEmpty() || v.any { !it.isFinite() }) return null
        val norm = sqrt(v.fold(0.0) { acc, x -> acc + x * x }).toFloat()
        return if (norm == 0f) null else FloatArray(v.size) { v[it] / norm }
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
