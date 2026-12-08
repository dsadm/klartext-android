package de.dsadm.klartext.stt.file

import android.content.Context
import android.net.Uri
import de.dsadm.klartext.stt.RecognizerProvider
import de.dsadm.klartext.stt.model.ModelStore
import de.dsadm.klartext.stt.model.SileroVad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import java.io.File

/** State of one file transcription, as emitted by [AudioFileTranscriber.transcribe]. */
sealed interface FileTranscription {
    data class Working(val progress: TranscriptionProgress) : FileTranscription
    /** The raw joined transcript, empty when the file contains no speech. */
    data class Done(val text: String) : FileTranscription
    data class Failed(val reason: Failure) : FileTranscription

    enum class Failure {
        /** Parakeet is not downloaded (or not verified). */
        SPEECH_MODEL_MISSING,
        /** The Silero VAD model is not downloaded (or not verified). */
        VAD_MODEL_MISSING,
        UNREADABLE,
        NO_AUDIO,
        UNSUPPORTED,
        CORRUPT,
        /** Longer than [AudioFileDecoder.MAX_DURATION_SECONDS]. */
        TOO_LONG,
    }
}

/**
 * Transcribes a whole audio file on the device: decode → find speech (Silero VAD) → Parakeet per
 * chunk → joined raw text. Audio stays in memory and never leaves the device.
 *
 * [vadStore] manages the VAD model download (consent and progress are up to the caller, as for
 * Parakeet). The speech recognizer is shared with the keyboard through [recognizers], so a
 * dictation started meanwhile waits until the current chunk is done.
 */
class AudioFileTranscriber(
    context: Context,
    private val recognizers: RecognizerProvider,
    val vadStore: ModelStore = vadModelStore(context),
    private val decoder: AudioFileDecoder = AudioFileDecoder(context),
) {
    /**
     * Cold flow: starts when collected, stops (and frees the codec) when the collector is cancelled.
     * Ends with exactly one [FileTranscription.Done] or [FileTranscription.Failed]; intermediate
     * progress may be conflated for slow collectors.
     */
    fun transcribe(uri: Uri): Flow<FileTranscription> = channelFlow {
        val recognizer = recognizers.get()
        if (recognizer == null) {
            send(FileTranscription.Failed(FileTranscription.Failure.SPEECH_MODEL_MISSING))
            return@channelFlow
        }
        val vadFile = vadStore.directory?.let { File(it, SileroVad.FILE_NAME) }
        if (!vadStore.isReady || vadFile == null) {
            send(FileTranscription.Failed(FileTranscription.Failure.VAD_MODEL_MISSING))
            return@channelFlow
        }
        val report = { progress: TranscriptionProgress -> trySend(FileTranscription.Working(progress)); Unit }

        report(TranscriptionProgress.of(TranscriptionStage.DECODING, 0f))
        val samples = try {
            decoder.decode(uri) { report(TranscriptionProgress.of(TranscriptionStage.DECODING, it)) }
        } catch (e: AudioDecodeException) {
            send(FileTranscription.Failed(e.reason.toFailure()))
            return@channelFlow
        }
        val text = LongAudioTranscriber(recognizer, SileroSpeechDetector(vadFile)).transcribe(samples, report)
        send(FileTranscription.Done(text))
    }.flowOn(Dispatchers.IO) // the model checks read preferences and the disk
        .buffer(Channel.CONFLATED)

    private fun AudioDecodeException.Reason.toFailure() = when (this) {
        AudioDecodeException.Reason.UNREADABLE -> FileTranscription.Failure.UNREADABLE
        AudioDecodeException.Reason.NO_AUDIO -> FileTranscription.Failure.NO_AUDIO
        AudioDecodeException.Reason.UNSUPPORTED -> FileTranscription.Failure.UNSUPPORTED
        AudioDecodeException.Reason.CORRUPT -> FileTranscription.Failure.CORRUPT
        AudioDecodeException.Reason.TOO_LONG -> FileTranscription.Failure.TOO_LONG
    }

    companion object {
        /** The store for the Silero VAD model, separate from Parakeet's download state. */
        fun vadModelStore(context: Context) = ModelStore(
            context = context,
            spec = SileroVad.spec,
            prefsName = "vad_downloads",
            downloadTitle = "Klartext · Pausenerkennung",
        )
    }
}
