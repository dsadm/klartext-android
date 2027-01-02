package de.dsadm.klartext.core.transcription

import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Drops text the speech models invent: subtitle credits from Whisper's training data
 * ("Untertitel im Auftrag des ZDF, 2021"), doubtful phrases like "Thank you." on a recording
 * with hardly any speech, and anything at all on a short live dictation without speech, where
 * Whisper writes "Thank you." and Parakeet "Oh", "Moment." or a French sentence.
 *
 * Whisper's no-speech probability would be the natural gate, but it is reported as 0 for these
 * cases, and Parakeet has none, so Klartext checks whether the recording holds a stretch loud
 * enough and long enough to be a word.
 *
 * Ported from Blitztext's `HallucinationFilter.swift` (MIT). The audio side works on mono
 * PCM float samples (-1..1) instead of reading a file.
 */
object HallucinationFilter {
    /** Credits and sign-offs that are never meant as dictation. Normalized, without years. */
    val credits: Set<String> = setOf(
        "untertitel im auftrag des zdf",
        "untertitel im auftrag des zdf für funk",
        "untertitelung im auftrag des zdf",
        "untertitelung des zdf",
        "untertitel des zdf",
        "untertitel der amara org community",
        "untertitel von der amara org community",
        "untertitel von amara org",
        "untertitel von stephanie geiges",
        "copyright wdr",
        "copyright swr",
        "vielen dank fürs zuschauen",
        "vielen dank für s zuschauen",
        "danke fürs zuschauen",
        "danke für s zuschauen",
        "abonniert den kanal",
        "bitte abonnieren",
        "abonniere meinen kanal",
        "subtitles by the amara org community",
        "subtitles by amara org",
        "thanks for watching",
        "thank you for watching",
        "thank you so much for watching",
        "please subscribe",
        "like and subscribe",
        "please like and subscribe",
    )

    /**
     * Short phrases people do say, so they only count as invented when the recording holds
     * hardly any speech: Whisper writes them on a cough or a click that passes the speech check.
     */
    val doubtfulPhrases: Set<String> = setOf(
        "vielen dank", "danke", "danke schön", "dankeschön", "tschüss", "tschüs",
        "bis zum nächsten mal", "bis bald", "bis dann", "das war s", "ende",
        "thank you", "thanks", "thank you very much", "you", "bye", "bye bye",
        "hmm", "hm", "mhm",
        "musik", "music", "applaus", "applause", "lachen",
        "swr", "wdr", "zdf", "ard",
    )

    /**
     * Answers people give quickly: a spoken "Ja." is one run of about 0.2 s, so only a recording
     * without a word-long run ([MINIMUM_VOICED_SECONDS]) makes them invented.
     */
    val quickAnswers: Set<String> = setOf("okay", "ok", "ja")

    /**
     * Shorter than this, the longest run of speech is no word: a quick "Ja." is one run of
     * about 0.2 s, a click, a chair or a mic bump gives one or two 30 ms frames.
     */
    const val MINIMUM_VOICED_SECONDS = 0.15

    /** Below this longest run, a doubtful phrase counts as invented. */
    const val DOUBTFUL_BELOW_SECONDS = 0.3

    /**
     * Only live dictations shorter than this are checked for speech before a model runs: an
     * accidental shortcut or tap. A longer recording may just be quiet (a whisper, a voice
     * across the room), so it is not thrown away for lack of speech.
     */
    const val ACCIDENTAL_RECORDING_SECONDS = 3.0

    /** True when the whole transcript is a credit. */
    fun isCredit(text: String): Boolean = phraseKey(text) in credits

    /** True when no run of speech in the recording is long enough to be a word. */
    fun hasNoSpeech(longestVoicedRun: Double): Boolean = longestVoicedRun < MINIMUM_VOICED_SECONDS

    /**
     * True when the whole transcript is a credit, or a doubtful phrase on a recording with
     * hardly any speech.
     */
    fun isInvented(text: String, longestVoicedRun: Double): Boolean {
        val key = phraseKey(text)
        if (key.isEmpty()) return false
        if (key in credits) return true
        if (key in quickAnswers) return hasNoSpeech(longestVoicedRun)
        return longestVoicedRun < DOUBTFUL_BELOW_SECONDS && key in doubtfulPhrases
    }

    /**
     * What Whisper's text leaves for a dictation. Null on hardly any speech when the text is
     * invented (a credit or a doubtful phrase on a cough or click), which counts as a dictation
     * without speech. A credit on a recording with speech leaves no text instead: someone
     * spoke, so the recording is kept for another try.
     */
    fun whisperText(text: String, longestVoicedRun: Double): String? {
        if (!isInvented(text, longestVoicedRun)) return removingTrailingCredits(text)
        return if (longestVoicedRun < DOUBTFUL_BELOW_SECONDS) null else ""
    }

    /** Longest run of speech in [samples] in seconds, see [VoicedRunMeter]. */
    fun longestVoicedRun(samples: FloatArray, sampleRate: Int = 16_000): Double {
        val meter = VoicedRunMeter(sampleRate)
        meter.add(samples)
        return meter.longestRun
    }

    /** What the recognizer's text for a recording is worth, see [heard]. */
    sealed interface Heard {
        /** Trimmed, never empty. */
        data class Text(val text: String) : Heard

        /** Nobody said anything. */
        data object Nothing : Heard

        /** Someone spoke, but the text is only credits. [raw] in case they really said that. */
        data class OnlyCredits(val raw: String) : Heard
    }

    /** What the recognizer's [raw] text for [samples] is worth. */
    fun heard(raw: String, samples: FloatArray, sampleRate: Int = 16_000): Heard {
        val run = longestVoicedRun(samples, sampleRate)
        val text = whisperText(raw, run)?.trim() ?: return Heard.Nothing
        return when {
            text.isNotEmpty() -> Heard.Text(text)
            raw.isBlank() || run < DOUBTFUL_BELOW_SECONDS -> Heard.Nothing
            else -> Heard.OnlyCredits(raw.trim())
        }
    }

    /**
     * True for a live dictation that was an accidental shortcut: shorter than
     * [ACCIDENTAL_RECORDING_SECONDS] and without a run of speech long enough to be a word. A
     * longer one is never dropped, it may just be quiet. False when [sampleRate] is not positive.
     *
     * Replaces Swift's `isAccidentalRecording(_ url:)`, which read the recording from a file.
     */
    fun isAccidentalRecording(samples: FloatArray, sampleRate: Int = 16_000): Boolean {
        if (sampleRate <= 0) return false
        if (samples.size.toDouble() / sampleRate >= ACCIDENTAL_RECORDING_SECONDS) return false
        return hasNoSpeech(longestVoicedRun(samples, sampleRate))
    }

    /**
     * Runs of speech in audio fed in pieces of any length: 30 ms frames, gaps of up to two
     * frames (60 ms) bridged, so a plosive does not split a word.
     *
     * A frame is speech above about -40 dBFS, or, when that is lower, 15 dB above the noise
     * floor of the recording (its quietest tenth of frames). At a low input volume (27 % on a
     * MacBook Pro, -5.5 dB) real speech stayed below -40 dBFS but 15 to 30 dB above a floor of
     * about -66 dBFS; a steady fan or hum stays within a few dB of its floor. Never below
     * -60 dBFS, so digital silence and dither are no speech.
     */
    class VoicedRunMeter(private val sampleRate: Int) {
        private val frameLength: Int = max(1, (sampleRate * 0.03).toInt())
        private var frameEnergy = 0f
        private var frameFill = 0

        /** RMS of every finished frame. */
        private val levels = ArrayList<Float>()

        /** Seconds of the longest run so far, including one still going on. */
        val longestRun: Double
            get() = (longestRun(levels, speechLevel(levels)) * frameLength).toDouble() / sampleRate

        /** Adds `samples[fromIndex until toIndex]`. */
        fun add(samples: FloatArray, fromIndex: Int = 0, toIndex: Int = samples.size) {
            for (index in fromIndex until toIndex) {
                val sample = samples[index]
                frameEnergy += sample * sample
                frameFill += 1
                if (frameFill == frameLength) {
                    levels.add(sqrt(frameEnergy / frameLength.toFloat()))
                    frameEnergy = 0f
                    frameFill = 0
                }
            }
        }

        companion object {
            const val LOUD_LEVEL = 0.01f
            const val ABOVE_NOISE_FLOOR = 5.62f
            const val QUIETEST_LEVEL = 0.001f

            /** The RMS a frame must exceed to count as speech. */
            fun speechLevel(levels: List<Float>): Float {
                if (levels.isEmpty()) return LOUD_LEVEL
                val noiseFloor = levels.sorted()[levels.size / 10]
                return min(LOUD_LEVEL, max(noiseFloor * ABOVE_NOISE_FLOOR, QUIETEST_LEVEL))
            }

            /** Frames in the longest run above [level]. */
            fun longestRun(levels: List<Float>, level: Float): Int {
                var longest = 0
                var runStart: Int? = null
                var lastVoiced = 0
                for ((index, frame) in levels.withIndex()) {
                    val start = runStart
                    if (frame > level) {
                        if (start == null) runStart = index
                        lastVoiced = index
                    } else if (start != null && index - lastVoiced > 2) {
                        longest = max(longest, lastVoiced - start + 1)
                        runStart = null
                    }
                }
                runStart?.let { longest = max(longest, lastVoiced - it + 1) }
                return longest
            }
        }
    }

    /**
     * Removes credits at the end of a transcript ("... bis morgen. Untertitel im Auftrag
     * des ZDF, 2021."). Works on any engine's text, so Parakeet output is covered too.
     */
    fun removingTrailingCredits(text: String): String {
        var result = text.trim()
        while (true) {
            val cut = trailingCreditStart(result) ?: break
            result = result.substring(0, cut).trim()
        }
        return result
    }

    /** Start of the last one to three sentences when together they are a credit. */
    private fun trailingCreditStart(text: String): Int? {
        if (text.isEmpty()) return null
        for (start in sentenceStarts(text).takeLast(3).asReversed()) {
            if (phraseKey(text.substring(start)) in credits) return start
        }
        return null
    }

    /**
     * Index 0 and every position after ".", "!", "?" or "…" plus whitespace, or after a
     * line break. "Amara.org" stays one sentence. "\r\n" is one line break, like one Swift Character.
     */
    private fun sentenceStarts(text: String): List<Int> {
        val starts = mutableListOf(0)
        var index = 0
        while (index < text.length) {
            val character = text[index]
            var next = index + 1
            if (character == '\r' && next < text.length && text[next] == '\n') next += 1
            if (isNewline(character) && next < text.length) {
                starts.add(next)
            } else if (character in ".!?…" && next < text.length && text[next].isWhitespace()) {
                starts.add(next)
            }
            index = next
        }
        return starts
    }

    /** Lowercased letters and digits, everything else becomes a single space. */
    fun normalized(text: String): String {
        val result = StringBuilder()
        var pendingSpace = false
        // True while the last code point went into the result, so combining marks follow their
        // base letter like in a Swift Character ("ü" stays one letter).
        var lastKept = false
        var index = 0
        // NFC first: Swift compares strings by canonical equivalence, so a decomposed "ü"
        // must still find the precomposed "ü" in the sets.
        val lower = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase()
        while (index < lower.length) {
            val codePoint = lower.codePointAt(index)
            index += Character.charCount(codePoint)
            if (isLetter(codePoint) || isNumber(codePoint) || (lastKept && isMark(codePoint))) {
                if (pendingSpace && result.isNotEmpty()) result.append(' ')
                result.appendCodePoint(codePoint)
                pendingSpace = false
                lastKept = true
            } else {
                pendingSpace = true
                lastKept = false
            }
        }
        return result.toString()
    }

    /** Like [normalized], without numbers, so "ZDF, 2021" and "ZDF 2017" match "zdf". */
    fun phraseKey(text: String): String =
        normalized(text)
            .split(' ')
            .filter { word -> word.isNotEmpty() && !word.codePoints().allMatch(::isNumber) }
            .joinToString(" ")

    private fun isLetter(codePoint: Int): Boolean = Character.isLetter(codePoint)

    /** Swift's `Character.isNumber`: any numeric code point, not only decimal digits. */
    private fun isNumber(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
        else -> false
    }

    private fun isMark(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }

    /** Swift's `Character.isNewline`. */
    private fun isNewline(character: Char): Boolean =
        character == '\n' || character == '\r' || character == '\u000B' || character == '\u000C' ||
            character == '\u0085' || character == ' ' || character == ' '
}
