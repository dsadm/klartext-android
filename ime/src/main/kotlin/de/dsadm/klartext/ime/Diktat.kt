package de.dsadm.klartext.ime

import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.ModeSelection
import de.dsadm.klartext.core.text.InsertionFitter
import de.dsadm.klartext.core.transcription.HallucinationFilter
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.ime.MicGesture.Action
import de.dsadm.klartext.ime.ui.AppTarget
import de.dsadm.klartext.ime.ui.Hint
import de.dsadm.klartext.ime.ui.KeyboardState
import de.dsadm.klartext.ime.ui.KeyboardState.Phase
import de.dsadm.klartext.stt.Microphone
import de.dsadm.klartext.stt.SpeechRecognizer
import de.dsadm.klartext.text.Klartext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * One Diktat after another in the keyboard: press the mic, speak, and the Klartext lands at the
 * cursor of the field it was dictated in.
 *
 * Switches threads nowhere itself: the slow dependencies ([modelReady], [recognizer], the
 * recognizer's work, the on-device model) move off the caller's thread on their own.
 */
class Diktat(
    private val scope: CoroutineScope,
    private val microphone: Microphone,
    private val modelReady: suspend () -> Boolean,
    private val recognizer: suspend () -> SpeechRecognizer?,
    private val meetingRunning: () -> Boolean,
    private val settings: () -> DictationSettings,
    private val klartext: Klartext,
    private val remember: suspend (String, Mode) -> Unit,
    private val recordError: (Throwable) -> Unit,
) {
    private val _state = MutableStateFlow(KeyboardState())
    val state: StateFlow<KeyboardState> = _state.asStateFlow()

    private val gesture = MicGesture()
    private var field: Field? = null

    /** The microphone being opened for the current press; its result is the hint when that failed. */
    private var opening: Deferred<Hint?>? = null

    /** Head start for the on-device model; cancelled when the Diktat is dropped. */
    private var preparing: Job? = null

    /** The keyboard opened in [field]. On a [restarting] field a tapped Modus stays. */
    fun enter(field: Field, restarting: Boolean) {
        stopListening()
        this.field = field
        val allowed = FieldPolicy.allowsDictation(field.inputType)
        val current = settings()
        _state.update {
            it.copy(
                dictationAllowed = allowed,
                hint = null,
                mode = if (restarting) it.mode else ModeSelection.forApp(field.app, current.appModes, current.defaultMode),
            )
        }
        if (allowed) warmUp()
    }

    /** The keyboard closed: a recording is dropped. */
    fun leave() {
        stopListening()
        field = null
    }

    fun press(atMillis: Long) = handle(gesture.press(atMillis))

    fun release(atMillis: Long) = handle(gesture.release(atMillis))

    /** A tapped Modus pill. While listening, the on-device model gets ready for the new Modus instead. */
    fun select(mode: Mode) {
        _state.update { it.copy(mode = mode) }
        if (_state.value.phase == Phase.LISTENING) prepare()
    }

    private fun handle(action: Action) {
        when (action) {
            Action.START -> startListening()
            Action.STOP -> finishListening()
            Action.NONE -> Unit
        }
    }

    private fun startListening() {
        if (_state.value.phase == Phase.WORKING) {
            gesture.cancel() // still writing the last text; ignore the press
            return
        }
        val blocker = when {
            !_state.value.dictationAllowed -> Hint(R.string.password_field)
            !microphone.hasPermission() -> Hint(R.string.need_microphone, AppTarget.SETUP)
            // A meeting runs in this same process. Android would let both record and silence one of
            // them, so the keyboard steps back and says the microphone is busy.
            meetingRunning() -> Hint(R.string.mic_unavailable)
            else -> null
        }
        if (blocker != null) {
            gesture.cancel()
            show(blocker)
            return
        }
        // Show "listening" at once. The model check reads the disk and opening the microphone talks
        // to the audio server; both can take a moment and must not freeze the keyboard.
        _state.update { it.copy(phase = Phase.LISTENING, hint = null) }
        opening = scope.async {
            val failure = when {
                !modelReady() -> Hint(R.string.need_model, AppTarget.SETUP)
                !microphone.start() -> Hint(R.string.mic_unavailable)
                else -> null
            }
            if (failure != null) {
                preparing?.cancel()
                gesture.cancel()
                // Released meanwhile: finishListening() shows the hint once it has waited for us.
                if (_state.value.phase == Phase.LISTENING) show(failure)
            }
            failure
        }
        prepare()
    }

    /**
     * The on-device model needs seconds to load and read the mode's instruction; do that while the
     * user still speaks, so only the Schreibschritt itself is left when they stop.
     */
    private fun prepare() {
        val mode = _state.value.mode
        preparing?.cancel()
        preparing = scope.launch { klartext.prepare(mode) }
    }

    private fun finishListening() {
        if (_state.value.phase != Phase.LISTENING) return
        val opened = opening ?: return
        opening = null
        val target = field
        val mode = _state.value.mode
        _state.update { it.copy(phase = Phase.WORKING) }
        scope.launch {
            val hint = try {
                opened.await() ?: transcribeAndInsert(target, mode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A bug in the Nachbearbeitung, the Verlauf or our own code must not take the keyboard down.
                recordError(e)
                Hint(R.string.recognition_failed)
            }
            // In another field by now: a hint there would be about something else.
            if (hint != null && target === field) show(hint) else _state.update { it.copy(phase = Phase.IDLE) }
        }
    }

    /** Recognises the recording and inserts its Klartext. Returns the hint to show, if any. */
    private suspend fun transcribeAndInsert(target: Field?, mode: Mode): Hint? {
        val samples = microphone.stop()
        val recognizer = recognizer() ?: return Hint(R.string.need_model, AppTarget.SETUP)
        if (HallucinationFilter.isAccidentalRecording(samples, SpeechRecognizer.SAMPLE_RATE)) return Hint(R.string.nothing_heard)
        val raw = try {
            recognizer.transcribe(samples)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return Hint(R.string.recognition_failed)
        }
        val voiced = HallucinationFilter.longestVoicedRun(samples, SpeechRecognizer.SAMPLE_RATE)
        val heard = HallucinationFilter.whisperText(raw, voiced)?.trim().orEmpty()
        if (heard.isEmpty()) return Hint(R.string.nothing_heard)
        val polished = klartext.of(heard, mode) ?: return Hint(R.string.nothing_heard)
        // Only into the field it was dictated in: never into another chat the user has moved on to.
        val stillThere = target?.takeIf { it === field }
        val text = if (stillThere == null) {
            polished.text
        } else {
            InsertionFitter.fit(polished.text, before = stillThere.textBefore(CONTEXT_CHARS), after = stillThere.textAfter(CONTEXT_CHARS))
                .also(stillThere::insert)
        }
        if (settings().historyEnabled) remember(text, mode)
        return polished.fallback?.hint()
    }

    private fun show(hint: Hint) {
        _state.update { it.copy(phase = Phase.IDLE, hint = hint) }
    }

    /** Loading the model takes a few seconds; start it as soon as the keyboard opens. */
    private fun warmUp() {
        scope.launch {
            // A failed warm-up is retried by the first Diktat; keep a note so it shows in the crash report.
            try {
                recognizer()?.warmUp()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                recordError(e)
            }
        }
    }

    private fun stopListening() {
        preparing?.cancel()
        gesture.cancel()
        opening?.let {
            it.cancel()
            opening = null
            microphone.cancel() // queued behind a start that is already under way
        }
        if (_state.value.phase == Phase.LISTENING) {
            _state.update { it.copy(phase = Phase.IDLE) }
        }
    }

    private companion object {
        const val CONTEXT_CHARS = 200
    }
}
