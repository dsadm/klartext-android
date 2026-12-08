package de.dsadm.klartext.stt.meeting

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Records the room at 16 kHz mono PCM16 straight into an encrypted [MeetingStore] file.
 * Everything runs on its own thread and is reported through [MeetingRecording]: the state
 * turns to Recording once the microphone delivers, and back to Idle with the reason when it ends
 * (stop, three-hour limit, storage full, microphone busy or lost). What was written stays.
 */
class MeetingRecorder(
    private val context: Context,
    private val store: MeetingStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile private var running = false

    /**
     * Call after [MeetingRecording.claim] succeeded. Returns at once. When the recording is over,
     * [onEnded] gets the reason on the recording thread; it must publish it with
     * [MeetingRecording.ended] (after the caller has let go of this recorder).
     */
    fun start(onEnded: (MeetingEnd) -> Unit) {
        running = true
        thread(name = "klartext-meeting") {
            val reason = try {
                record()
            } catch (_: Exception) {
                // Keystore trouble (GeneralSecurityException) or an audio driver surprise: end
                // cleanly instead of crashing. Chunks already written stay readable.
                MeetingEnd.FAILED
            }
            running = false
            onEnded(reason)
        }
    }

    /** Ends the recording; the thread seals the last chunk and reports [MeetingEnd.USER]. */
    fun stop() {
        running = false
    }

    @SuppressLint("MissingPermission") // checked right below
    private fun record(): MeetingEnd {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return MeetingEnd.FAILED
        }
        if (store.usableBytes() < MIN_FREE_BYTES) return MeetingEnd.STORAGE_FULL
        val minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBytes <= 0) return MeetingEnd.FAILED
        val audio = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBytes, SAMPLE_RATE * 2))
        } catch (_: RuntimeException) {
            return MeetingEnd.MIC_BUSY
        }
        try {
            if (audio.state != AudioRecord.STATE_INITIALIZED) return MeetingEnd.MIC_BUSY
            try {
                audio.startRecording()
            } catch (_: IllegalStateException) {
                return MeetingEnd.MIC_BUSY
            }
            if (audio.recordingState != AudioRecord.RECORDSTATE_RECORDING) return MeetingEnd.MIC_BUSY
            val buffer = ShortArray(SAMPLE_RATE / 10)
            val first = audio.read(buffer, 0, buffer.size)
            // Another app holds the microphone: Android either refuses or hands us silence.
            if (first <= 0 || isSilenced(audio)) return MeetingEnd.MIC_BUSY
            if (!running) return MeetingEnd.USER
            return writeUntilEnd(audio, buffer, first)
        } finally {
            try {
                audio.stop()
            } catch (_: IllegalStateException) {
                // never started; release() frees the microphone anyway
            }
            audio.release()
        }
    }

    private fun writeUntilEnd(audio: AudioRecord, buffer: ShortArray, firstRead: Int): MeetingEnd {
        val startedAt = clock()
        val (id, writer) = try {
            store.create(startedAt, SAMPLE_RATE)
        } catch (_: IOException) {
            return MeetingEnd.STORAGE_FULL
        }
        val budget = RecordingBudget(SAMPLE_RATE, RecordingBudget.MEETING_MAX_SECONDS)
        MeetingRecording.recording(id, startedAt, 0, silenced = false)
        var reason = MeetingEnd.USER
        var lastSecond = 0L
        var read = firstRead
        var reads = 0
        try {
            while (true) {
                val kept = budget.take(read)
                writer.write(buffer, 0, kept)
                val elapsed = budget.elapsedMillis
                if (elapsed / 1_000 != lastSecond) {
                    lastSecond = elapsed / 1_000
                    // A phone call can silence us mid-meeting; the screen says so, recording goes on.
                    MeetingRecording.recording(id, startedAt, elapsed, silenced = isSilenced(audio))
                }
                if (budget.exhausted) {
                    reason = MeetingEnd.LIMIT
                    break
                }
                if (++reads % SPACE_CHECK_READS == 0 && store.usableBytes() < MIN_FREE_BYTES) {
                    reason = MeetingEnd.STORAGE_FULL
                    break
                }
                if (!running) break
                read = audio.read(buffer, 0, buffer.size)
                if (read < 0) {
                    reason = MeetingEnd.MIC_LOST
                    break
                }
            }
        } catch (_: IOException) {
            // Disk full mid-write: the chunks before are complete, a cut tail is ignored on reading.
            reason = MeetingEnd.STORAGE_FULL
        } finally {
            // Also after keystore errors: close the file and record what really is readable.
            try {
                writer.close()
            } catch (_: Exception) {
                if (reason == MeetingEnd.USER) reason = MeetingEnd.STORAGE_FULL
            }
            try {
                store.finish(id)
            } catch (_: IOException) {
                // The list recovers the duration from the audio file.
            }
        }
        return reason
    }

    private fun isSilenced(audio: AudioRecord): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && audio.activeRecordingConfiguration?.isClientSilenced == true

    companion object {
        /** What Parakeet and the speaker diarization (Ticket 21) expect. */
        const val SAMPLE_RATE = 16_000
        /** Stop before the phone is completely full; ~10 min of audio is 19 MB. */
        private const val MIN_FREE_BYTES = 50L * 1024 * 1024
        /** Reads are 100 ms, so free space is checked every 10 s. */
        private const val SPACE_CHECK_READS = 100
    }
}
