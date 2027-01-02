package de.dsadm.klartext.stt

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Records 16 kHz mono float audio into memory. Nothing is written to disk.
 * Recording stops by itself after [maxSeconds] so a forgotten tap can't fill the memory, and says so.
 *
 * Opening, starting and stopping the microphone are calls into the audio server that can take
 * hundreds of milliseconds, so they never run on the caller's thread: [start] and [stop] run one
 * after the other on a control thread, and only the reading thread touches the [AudioRecord]
 * once it records. That thread also stops and frees it, so it is never freed under a running read.
 */
class AudioRecorder(private val context: Context, private val maxSeconds: Int = 300) : Microphone {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "klartext-audio-control") }
    private val control = executor.asCoroutineDispatcher()
    private var session: Session? = null // only touched on [control]

    override fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override suspend fun start(onLimit: () -> Unit): Boolean = withContext(control) { open(onLimit) }

    /** Stops and returns everything recorded since [start]; empty when nothing was recording. */
    override suspend fun stop(): FloatArray = withContext(control) { finish() }

    /** Stops without waiting, e.g. when the keyboard closes; the recording is dropped. */
    override fun cancel() {
        if (!executor.isShutdown) executor.execute { finish() }
    }

    /** Stops and frees the control thread. The recorder can't be used afterwards. */
    fun close() {
        cancel()
        executor.shutdown()
    }

    @SuppressLint("MissingPermission") // checked via hasPermission() right before.
    private fun open(onLimit: () -> Unit): Boolean {
        if (session != null || !hasPermission()) return false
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
        try {
            audio.startRecording()
        } catch (_: IllegalStateException) {
            audio.release()
            return false
        }
        session = Session(audio, rate, limit = rate * maxSeconds, onLimit)
        return true
    }

    private fun finish(): FloatArray {
        val current = session ?: return FloatArray(0)
        session = null
        return current.finish()
    }

    /** One recording. The reading thread owns [audio] and frees it when its loop ends. */
    private class Session(private val audio: AudioRecord, rate: Int, private val limit: Int, onLimit: () -> Unit) {
        @Volatile private var running = true
        private val lock = Any()
        private var buffer = FloatArray(rate * 10)
        private var size = 0

        private val reader = thread(name = "klartext-audio") {
            var full = false
            try {
                val chunk = FloatArray(rate / 10)
                while (running) {
                    val read = audio.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
                    if (read <= 0) continue
                    synchronized(lock) {
                        if (size + read > limit) {
                            running = false
                            full = true
                            return@synchronized
                        }
                        if (size + read > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, size + read))
                        System.arraycopy(chunk, 0, buffer, size, read)
                        size += read
                    }
                }
            } finally {
                try {
                    audio.stop()
                } catch (_: IllegalStateException) {
                    // Never started properly; release() below still frees the microphone.
                }
                audio.release()
            }
            if (full) onLimit()
        }

        /**
         * Ends the recording and returns its samples. Waits for the current 100 ms read to end;
         * if the audio driver hangs, it returns what it has and the reader frees the
         * microphone once the read comes back.
         */
        fun finish(): FloatArray {
            running = false
            reader.join(STOP_WAIT_MS)
            return synchronized(lock) { buffer.copyOf(size) }
        }
    }

    private companion object {
        const val STOP_WAIT_MS = 1_000L
    }
}
