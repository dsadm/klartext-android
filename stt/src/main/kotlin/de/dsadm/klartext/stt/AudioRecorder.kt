package de.dsadm.klartext.stt

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlin.concurrent.thread

/**
 * Records 16 kHz mono float audio into memory. Nothing is written to disk.
 * Recording stops by itself after [maxSeconds] so a forgotten tap can't fill the memory.
 */
class AudioRecorder(private val context: Context, private val maxSeconds: Int = 300) {
    private var record: AudioRecord? = null
    private var worker: Thread? = null
    @Volatile private var running = false
    private var buffer = FloatArray(0)
    private var size = 0
    private val lock = Any()

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Starts recording. Returns false when the microphone is not available. */
    @SuppressLint("MissingPermission") // checked via hasPermission() right before.
    fun start(): Boolean {
        if (running || !hasPermission()) return false
        val rate = SpeechRecognizer.SAMPLE_RATE
        val minBytes = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        if (minBytes <= 0) return false
        val audio = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT, maxOf(minBytes, rate * 4 / 5))
        } catch (_: RuntimeException) {
            return false
        }
        if (audio.state != AudioRecord.STATE_INITIALIZED) {
            audio.release()
            return false
        }
        synchronized(lock) {
            buffer = FloatArray(rate * 10)
            size = 0
        }
        try {
            audio.startRecording()
        } catch (_: IllegalStateException) {
            audio.release()
            return false
        }
        record = audio
        running = true
        worker = thread(name = "klartext-audio") {
            val chunk = FloatArray(rate / 10)
            val limit = rate * maxSeconds
            while (running) {
                val read = audio.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
                if (read <= 0) continue
                synchronized(lock) {
                    if (size + read > limit) {
                        running = false
                        return@synchronized
                    }
                    if (size + read > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, size + read))
                    System.arraycopy(chunk, 0, buffer, size, read)
                    size += read
                }
            }
        }
        return true
    }

    /** Stops and returns everything recorded since [start]. */
    fun stop(): FloatArray {
        running = false
        worker?.join(1_000)
        worker = null
        record?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
                // Never started properly; release() below still frees the microphone.
            }
            it.release()
        }
        record = null
        return synchronized(lock) { buffer.copyOf(size).also { buffer = FloatArray(0); size = 0 } }
    }

    val isRecording: Boolean get() = running
}
