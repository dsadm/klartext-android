package de.dsadm.klartext.core.transcription

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Ported from `HallucinationFilterTests` in Blitztext's `DictationEdgeTests.swift`, plus Android-side cases. */
class HallucinationFilterTest {
    // Seeded, so the noise is the same on every run (Swift used an unseeded generator).
    private val random = Random(42)

    @Test
    fun `credits are always invented`() {
        assertTrue(HallucinationFilter.isCredit("Untertitel im Auftrag des ZDF, 2021"))
        assertTrue(HallucinationFilter.isCredit("Untertitel der Amara.org-Community"))
        assertTrue(HallucinationFilter.isCredit("Thanks for watching!"))
        assertFalse(HallucinationFilter.isCredit("Vielen Dank."))
        assertFalse(HallucinationFilter.isCredit("1234"))
    }

    /**
     * Review of #68: a cough or click of 0.15 to 0.3 s passes the speech check, and Whisper
     * wrote "Thank you." on it again. Said with real speech, the phrase stays.
     */
    @Test
    fun `doubtful phrase only counts with hardly any speech`() {
        assertTrue(HallucinationFilter.isInvented("Thank you.", longestVoicedRun = 0.2))
        assertTrue(HallucinationFilter.isInvented("Vielen Dank.", longestVoicedRun = 0.25))
        assertFalse(HallucinationFilter.isInvented("Vielen Dank.", longestVoicedRun = 0.9))
        assertFalse(HallucinationFilter.isInvented("Danke, bis morgen", longestVoicedRun = 0.2))
        assertTrue(HallucinationFilter.isInvented("Untertitel im Auftrag des ZDF, 2021", longestVoicedRun = 5.0))
        assertFalse(HallucinationFilter.isInvented("", longestVoicedRun = 0.0))
    }

    /**
     * Review of #69: Whisper's invented phrase on a cough or click counts as no speech, so a
     * short recording goes instead of being kept as "Aufnahme ohne Text"; real text stays.
     */
    @Test
    fun `whisper text on hardly any speech counts as no speech`() {
        assertNull(HallucinationFilter.whisperText("Thank you.", longestVoicedRun = 0.2))
        assertNull(HallucinationFilter.whisperText("Untertitel im Auftrag des ZDF, 2021", longestVoicedRun = 0.2))
        // Speech under the credit: no text, but not "no speech", so the recording is kept.
        assertEquals("", HallucinationFilter.whisperText("Untertitel im Auftrag des ZDF, 2021", longestVoicedRun = 5.0))
        assertEquals("Vielen Dank.", HallucinationFilter.whisperText("Vielen Dank.", longestVoicedRun = 0.9))
        assertEquals("Bis morgen.", HallucinationFilter.whisperText("Bis morgen.", longestVoicedRun = 0.2))
    }

    @Test
    fun `measures voiced audio`() {
        val silence = FloatArray(16_000)
        val roomNoise = FloatArray(16_000) { noise(0.003f) }
        val speech = FloatArray(16_000) { (sin(it.toDouble() / 8) * 0.2).toFloat() }
        assertEquals(0.0, HallucinationFilter.longestVoicedRun(silence))
        assertEquals(0.0, HallucinationFilter.longestVoicedRun(roomNoise))
        assertTrue(HallucinationFilter.longestVoicedRun(speech) > 0.9)
        assertTrue(HallucinationFilter.hasNoSpeech(longestVoicedRun = HallucinationFilter.longestVoicedRun(roomNoise)))
    }

    @Test
    fun `short answer is one run and clicks are not`() {
        // "Ja." said quickly: 0.2 s of speech, one continuous run.
        val speech = tone(seconds = 0.2, total = 1.0)
        assertEquals(0.21, HallucinationFilter.longestVoicedRun(speech), 0.031)
        assertFalse(HallucinationFilter.hasNoSpeech(longestVoicedRun = HallucinationFilter.longestVoicedRun(speech)))

        // Three keyboard clicks: loud, but only one or two frames each, far below a word.
        val clicks = FloatArray(16_000)
        for (click in listOf(2_000, 6_000, 10_000)) {
            for (index in click until click + 160) clicks[index] = 0.6f
        }
        assertTrue(HallucinationFilter.longestVoicedRun(clicks) < 0.12)
        assertTrue(HallucinationFilter.hasNoSpeech(longestVoicedRun = HallucinationFilter.longestVoicedRun(clicks)))
    }

    @Test
    fun `pieces of any length measure the same`() {
        val samples = FloatArray(8_000) + tone(seconds = 0.4, total = 0.4) +
            FloatArray(4_800) + tone(seconds = 0.25, total = 1.0)
        val meter = HallucinationFilter.VoicedRunMeter(sampleRate = 16_000)
        var start = 0
        while (start < samples.size) {
            val end = minOf(start + 1_000, samples.size)
            meter.add(samples, start, end)
            start = end
        }
        assertEquals(HallucinationFilter.longestVoicedRun(samples), meter.longestRun)
        assertEquals(0.42, meter.longestRun, 0.031)
    }

    // Adapted: Swift wrote a 16-bit WAV and read it back with `longestVoicedRun(in:)`. On Android the
    // recording arrives as samples, so the same audio is quantized to 16 bit and measured directly.
    @Test
    fun `reads the run from a recording`() {
        val silent = pcm16(FloatArray(32_000) { noise(0.003f) })
        assertEquals(0.0, HallucinationFilter.longestVoicedRun(silent, 16_000))

        val spoken = pcm16(FloatArray(16_000) + tone(seconds = 0.3, total = 2.0))
        assertTrue(HallucinationFilter.longestVoicedRun(spoken, 16_000) >= 0.15)
    }

    @Disabled("No files on Android: samples are always readable, so there is no 'unreadable recording' case")
    @Test
    fun `unreadable file is unknown`() {
        // Swift: longestVoicedRun(in: missing.wav) == nil, isAccidentalRecording(missing.wav) == false.
    }

    /**
     * At 27 % input volume a MacBook Pro recorded speech that never reached -40 dBFS, and every
     * dictation ended in "keine Sprache". Only a short live dictation is dropped for lack of
     * speech now, as on iOS; a longer one always reaches the model.
     */
    // Adapted: WAV files replaced by 16-bit quantized samples; the missing-file case is in the disabled test above.
    @Test
    fun `only a short dictation is dropped without speech`() {
        assertTrue(HallucinationFilter.isAccidentalRecording(pcm16(roomNoise(seconds = 1.0)), 16_000))
        assertFalse(HallucinationFilter.isAccidentalRecording(pcm16(tone(seconds = 0.3, total = 2.0)), 16_000))
        assertFalse(HallucinationFilter.isAccidentalRecording(pcm16(roomNoise(seconds = 5.0)), 16_000))
    }

    /**
     * The same recording, measured: speech at about -45 dBFS over a floor of about -66 dBFS is
     * speech, also in a short dictation. A steady hum below -40 dBFS or a quiet click is none.
     */
    @Test
    fun `quiet speech counts above the noise floor`() {
        val floor = FloatArray(32_000) { noise(0.0009f) }
        val answer = FloatArray(8_000) + tone(seconds = 0.5, total = 1.5, amplitude = 0.008f)
        val quietAnswer = FloatArray(answer.size) { floor[it] + answer[it] }
        assertTrue(HallucinationFilter.longestVoicedRun(quietAnswer) >= 0.45)
        // Adapted: Swift wrote this to a 16-bit WAV before isAccidentalRecording.
        assertFalse(HallucinationFilter.isAccidentalRecording(pcm16(quietAnswer), 16_000))

        val hum = tone(seconds = 2.0, total = 2.0, amplitude = 0.0045f)
        assertEquals(0.0, HallucinationFilter.longestVoicedRun(hum))

        val click = FloatArray(8_000) + tone(seconds = 0.06, total = 1.5, amplitude = 0.008f)
        val quietClick = FloatArray(click.size) { floor[it] + click[it] }
        assertTrue(HallucinationFilter.hasNoSpeech(longestVoicedRun = HallucinationFilter.longestVoicedRun(quietClick)))
    }

    @Test
    fun `removes trailing credits`() {
        assertEquals(
            "Wir sehen uns morgen.",
            HallucinationFilter.removingTrailingCredits("Wir sehen uns morgen. Untertitel im Auftrag des ZDF, 2021."),
        )
        assertEquals(
            "Bis morgen!",
            HallucinationFilter.removingTrailingCredits("Bis morgen! Untertitel der Amara.org-Community"),
        )
        assertEquals("", HallucinationFilter.removingTrailingCredits("Danke fürs Zuschauen!"))
        assertEquals(
            "Die Untertitel im Auftrag des ZDF sind gut.",
            HallucinationFilter.removingTrailingCredits("Die Untertitel im Auftrag des ZDF sind gut."),
        )
    }

    // ---- Android-side cases beyond the Swift suite ----

    @Test
    fun `every credit phrase family is recognised with punctuation, case and years`() {
        val spelled = listOf(
            "Untertitel im Auftrag des ZDF für funk, 2017",
            "Untertitelung im Auftrag des ZDF, 2020",
            "Untertitelung des ZDF, 2020",
            "Untertitel des ZDF, 2020",
            "Untertitel von der Amara.org-Community",
            "Untertitel von Amara.org",
            "Untertitel von Stephanie Geiges",
            "Copyright WDR 2021",
            "Copyright SWR 2020",
            "Vielen Dank fürs Zuschauen!",
            "Vielen Dank für's Zuschauen!",
            "Danke für's Zuschauen.",
            "Abonniert den Kanal!",
            "Bitte abonnieren!",
            "Abonniere meinen Kanal.",
            "Subtitles by the Amara.org community",
            "Subtitles by Amara.org",
            "Thank you for watching.",
            "Thank you so much for watching!",
            "Please subscribe.",
            "Like and subscribe!",
            "Please like and subscribe.",
        )
        for (text in spelled) assertTrue(HallucinationFilter.isCredit(text), text)
        for (credit in HallucinationFilter.credits) {
            assertTrue(HallucinationFilter.isInvented(credit.uppercase() + ".", longestVoicedRun = 10.0), credit)
        }
    }

    @Test
    fun `every doubtful phrase is invented below the threshold and kept above it`() {
        for (phrase in HallucinationFilter.doubtfulPhrases) {
            val text = phrase.replaceFirstChar { it.uppercase() } + "."
            assertTrue(HallucinationFilter.isInvented(text, longestVoicedRun = 0.29), phrase)
            assertFalse(HallucinationFilter.isInvented(text, longestVoicedRun = 0.3), phrase)
            assertNull(HallucinationFilter.whisperText(text, longestVoicedRun = 0.0), phrase)
            assertEquals(text, HallucinationFilter.whisperText(text, longestVoicedRun = 0.3), phrase)
        }
        assertTrue(HallucinationFilter.isInvented("Das war's.", longestVoicedRun = 0.1))
        assertTrue(HallucinationFilter.isInvented("Tschüss!", longestVoicedRun = 0.1))
    }

    @Test
    fun `a quick answer counts, on a click it is invented`() {
        val quick = tone(seconds = 0.2, total = 1.0)
        for (answer in listOf("Ja.", "Okay.", "OK")) {
            assertEquals(HallucinationFilter.Heard.Text(answer), HallucinationFilter.heard(answer, quick))
            assertEquals(HallucinationFilter.Heard.Nothing, HallucinationFilter.heard(answer, FloatArray(64_000)))
        }
        assertEquals(HallucinationFilter.Heard.Nothing, HallucinationFilter.heard("Thank you.", quick))
    }

    @Test
    fun `only credits over real speech are told apart from silence`() {
        val speech = tone(seconds = 2.0, total = 2.0)
        for (credit in listOf("Bitte abonnieren!", "Thanks for watching! Please subscribe.")) {
            assertEquals(HallucinationFilter.Heard.OnlyCredits(credit), HallucinationFilter.heard(credit, speech))
            assertEquals(HallucinationFilter.Heard.Nothing, HallucinationFilter.heard(credit, FloatArray(64_000)))
        }
        assertEquals(HallucinationFilter.Heard.Nothing, HallucinationFilter.heard(" ", speech))
    }

    @Test
    fun `thresholds are kept verbatim`() {
        assertEquals(0.15, HallucinationFilter.MINIMUM_VOICED_SECONDS)
        assertEquals(0.3, HallucinationFilter.DOUBTFUL_BELOW_SECONDS)
        assertEquals(3.0, HallucinationFilter.ACCIDENTAL_RECORDING_SECONDS)
        assertTrue(HallucinationFilter.hasNoSpeech(longestVoicedRun = 0.149))
        assertFalse(HallucinationFilter.hasNoSpeech(longestVoicedRun = 0.15))
    }

    @Test
    fun `silence and short noise are accidental, empty input or unknown rate is not`() {
        assertTrue(HallucinationFilter.isAccidentalRecording(FloatArray(16_000), 16_000))
        assertTrue(HallucinationFilter.isAccidentalRecording(FloatArray(800) { noise(0.003f) }, 16_000))
        assertTrue(HallucinationFilter.isAccidentalRecording(FloatArray(0), 16_000))
        assertFalse(HallucinationFilter.isAccidentalRecording(FloatArray(16_000), 0))
        // 2.99 s is still short, 3 s is not.
        assertTrue(HallucinationFilter.isAccidentalRecording(FloatArray(47_840), 16_000))
        assertFalse(HallucinationFilter.isAccidentalRecording(FloatArray(48_000), 16_000))
    }

    @Test
    fun `meter works at another sample rate`() {
        // 48 kHz: 30 ms frames of 1440 samples, a 0.5 s tone burst stays about 0.5 s.
        val samples = FloatArray(48_000) { index ->
            val t = index / 48_000.0
            if (t < 0.5) (sin(t * 2 * PI * 180) * 0.08).toFloat() else 0f
        }
        assertEquals(0.51, HallucinationFilter.longestVoicedRun(samples, 48_000), 0.031)
    }

    @Test
    fun `normalized and phrase key`() {
        assertEquals("untertitel der amara org community", HallucinationFilter.normalized("Untertitel der Amara.org-Community"))
        assertEquals("zdf 2021", HallucinationFilter.normalized("  ZDF, 2021!"))
        assertEquals("zdf", HallucinationFilter.phraseKey("ZDF, 2021"))
        assertEquals("", HallucinationFilter.phraseKey("1234"))
        // Decomposed umlaut (u + combining diaeresis) is the same letter, like in a Swift String.
        assertEquals("danke fürs zuschauen", HallucinationFilter.normalized("Danke fürs Zuschauen!"))
        assertTrue(HallucinationFilter.isCredit("Danke fürs Zuschauen!"))
        assertEquals("tschüss", HallucinationFilter.phraseKey("„Tschüss!“ 😀"))
    }

    @Test
    fun `trailing credits after line breaks and ellipses`() {
        assertEquals("Bis morgen", HallucinationFilter.removingTrailingCredits("Bis morgen\r\nUntertitel im Auftrag des ZDF, 2021"))
        assertEquals("Na gut…", HallucinationFilter.removingTrailingCredits("Na gut… Thanks for watching! Please subscribe."))
        assertEquals("Amara.org ist toll.", HallucinationFilter.removingTrailingCredits("  Amara.org ist toll.  "))
    }

    private fun noise(limit: Float): Float = (random.nextDouble(-limit.toDouble(), limit.toDouble())).toFloat()

    private fun roomNoise(seconds: Double): FloatArray = FloatArray((seconds * 16_000).toInt()) { noise(0.003f) }

    private fun tone(seconds: Double, total: Double, amplitude: Float = 0.08f): FloatArray =
        FloatArray((total * 16_000).toInt()) { index ->
            val t = index / 16_000.0
            if (t < seconds) sin(t * 2 * PI * 180).toFloat() * amplitude else 0f
        }

    /** What a 16-bit PCM round trip leaves of the samples. */
    private fun pcm16(samples: FloatArray): FloatArray =
        FloatArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * 32_767f).toInt().toShort() / 32_767f }
}
