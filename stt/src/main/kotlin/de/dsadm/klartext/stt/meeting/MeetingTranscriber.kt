package de.dsadm.klartext.stt.meeting

import android.content.Context
import de.dsadm.klartext.stt.ExclusiveResource
import de.dsadm.klartext.stt.RecognizerProvider
import de.dsadm.klartext.stt.SpeechRecognizer
import de.dsadm.klartext.stt.model.ModelStore
import de.dsadm.klartext.stt.model.SpeakerModels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** State of one meeting transcription, as emitted by [MeetingTranscriber.transcribe]. */
sealed interface MeetingTranscription {
    data class Working(val progress: MeetingProgress) : MeetingTranscription
    /** Raw turns (no clean-up yet); never empty. */
    data class Done(val turns: List<SpeakerTurn>) : MeetingTranscription
    data class Failed(val reason: Failure) : MeetingTranscription

    enum class Failure {
        /** Parakeet is not downloaded (or not verified). */
        SPEECH_MODEL_MISSING,
        /** The speaker models are not downloaded (or not verified). */
        SPEAKER_MODELS_MISSING,
        /** The audio file is gone. */
        AUDIO_MISSING,
        /** The audio doesn't decrypt or isn't meeting audio. */
        CORRUPT,
        /** Nothing was said, or nothing the recognizer understood. */
        NO_SPEECH,
    }
}

/**
 * Transcribes a recorded meeting on the device with speakers: reads the encrypted audio block by
 * block ([MeetingTranscriptionPipeline]), so memory stays flat even for the 3-hour maximum.
 * Audio never leaves the device and is not changed here; deleting it is up to the caller.
 *
 * [speakerStore] manages the speaker model download (consent and progress are up to the caller).
 * Parakeet is shared with the keyboard through [recognizers].
 */
class MeetingTranscriber(
    private val store: MeetingStore,
    private val recognizers: RecognizerProvider,
    val speakerStore: ModelStore,
) {
    /**
     * One transcription at a time. A cancelled run can't stop the native diarization of its
     * current block (see [SherpaSpeakerModels.diarize]); a new run waits for it instead of
     * competing for CPU and memory.
     */
    private val running = Mutex()

    /**
     * Cold flow: starts when collected, stops when the collector is cancelled (after the native
     * step that is running). Ends with exactly one [MeetingTranscription.Done] or
     * [MeetingTranscription.Failed]; progress may be conflated. Other errors are thrown.
     */
    fun transcribe(meeting: Meeting, speakers: Int?): Flow<MeetingTranscription> = channelFlow {
        val recognizer = recognizers.get()
        if (recognizer == null) {
            send(MeetingTranscription.Failed(MeetingTranscription.Failure.SPEECH_MODEL_MISSING))
            return@channelFlow
        }
        val dir = speakerStore.directory
        if (!speakerStore.isReady || dir == null) {
            send(MeetingTranscription.Failed(MeetingTranscription.Failure.SPEAKER_MODELS_MISSING))
            return@channelFlow
        }
        if (!store.hasAudio(meeting.id)) {
            send(MeetingTranscription.Failed(MeetingTranscription.Failure.AUDIO_MISSING))
            return@channelFlow
        }
        if (meeting.sampleRate != SpeechRecognizer.SAMPLE_RATE) {
            send(MeetingTranscription.Failed(MeetingTranscription.Failure.CORRUPT))
            return@channelFlow
        }
        val totalSamples = meeting.durationMillis * meeting.sampleRate / 1_000
        val turns = try {
            running.withLock {
                SherpaSpeakerModels(dir).use { models ->
                    store.openAudio(meeting.id).use { audio ->
                        MeetingTranscriptionPipeline(recognizer, models, models)
                            .run(audio::next, totalSamples, speakers) { trySend(MeetingTranscription.Working(it)) }
                    }
                }
            }
        } catch (_: MeetingAudioCorruptException) {
            send(MeetingTranscription.Failed(MeetingTranscription.Failure.CORRUPT))
            return@channelFlow
        } catch (_: ExclusiveResource.ClosedException) {
            // Parakeet was removed while we were transcribing.
            send(MeetingTranscription.Failed(MeetingTranscription.Failure.SPEECH_MODEL_MISSING))
            return@channelFlow
        }
        send(
            if (turns.isEmpty()) {
                MeetingTranscription.Failed(MeetingTranscription.Failure.NO_SPEECH)
            } else {
                MeetingTranscription.Done(turns)
            },
        )
    }.flowOn(Dispatchers.IO) // reading the encrypted file and the model checks touch the disk
        .buffer(Channel.CONFLATED)

    companion object {
        /** The store for the two speaker models, separate from Parakeet's and the VAD's download state. */
        fun speakerModelStore(context: Context) = ModelStore(
            context = context,
            spec = SpeakerModels.spec,
            prefsName = "speaker_model_downloads",
            downloadTitle = "Klartext · Sprecher-Erkennung",
        )
    }
}
