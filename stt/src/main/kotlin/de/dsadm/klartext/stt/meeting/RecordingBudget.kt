package de.dsadm.klartext.stt.meeting

import java.util.Locale

/**
 * Counts recorded samples and caps a recording at [maxSeconds]. Time comes from the samples,
 * not the wall clock, so the shown duration is exactly the audio that was kept.
 * Not thread-safe; the recording thread owns it.
 */
class RecordingBudget(private val sampleRate: Int, maxSeconds: Int) {
    private val maxSamples = sampleRate.toLong() * maxSeconds
    private var recorded = 0L

    /** How many of [available] new samples to keep; 0 once the limit is reached. */
    fun take(available: Int): Int {
        val kept = minOf(available.toLong(), maxSamples - recorded).toInt().coerceAtLeast(0)
        recorded += kept
        return kept
    }

    val exhausted: Boolean get() = recorded >= maxSamples

    val elapsedMillis: Long get() = recorded * 1_000 / sampleRate

    companion object {
        /** Three hours; long enough for any meeting, short enough to never fill the phone by accident. */
        const val MEETING_MAX_SECONDS = 3 * 60 * 60
    }
}

/** "0:05", "12:34", "1:02:03" – for the timer on screen and in the notification. */
fun formatElapsed(millis: Long): String {
    val total = millis / 1_000
    val hours = total / 3_600
    val minutes = total % 3_600 / 60
    val seconds = total % 60
    return if (hours > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}
