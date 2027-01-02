package de.dsadm.klartext.ime

import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.ModeSelection
import de.dsadm.klartext.core.text.InsertionFitter
import de.dsadm.klartext.core.transcription.HallucinationFilter
import de.dsadm.klartext.core.transcription.HallucinationFilter.Heard
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.ime.MicGesture.Action
import de.dsadm.klartext.ime.ui.AppTarget
import de.dsadm.klartext.ime.ui.Hint
import de.dsadm.klartext.ime.ui.KeyboardState
import de.dsadm.klartext.ime.ui.KeyboardState.Phase
import de.dsadm.klartext.stt.Microphone
import de.dsadm.klartext.stt.SpeechRecognizer
import de.dsadm.klartext.text.Klartext
import de.dsadm.klartext.text.Polished
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext

/**
 * One Diktat after another in the keyboard: press the mic, speak, and the Klartext lands at the
 * cursor of the field it was dictated in.
 *
 * The slow dependencies ([modelReady], [recognizer], the recognizer's work, [klartext]) move off
 * the caller's thread on their own; only judging the recording itself is moved to [cpu] here.
 */
class Diktat(
    /** Ends with the keyboard: recording, warming up. */
    private val scope: CoroutineScope,
    /**
     * Outlives the keyboard, on the same thread as [scope]: what was spoken is written to the end even
     * if the user switches to another keyboard meanwhile, which destroys this one.
     */
    private val writing: CoroutineScope,
    private val microphone: Microphone,
    private val modelReady: suspend () -> Boolean,
    private val recognizer: suspend () -> SpeechRecognizer?,
    private val meetingRunning: () -> Boolean,
    private val settings: () -> DictationSettings,
    private val klartext: Klartext,
    private val remember: suspend (String, Mode) -> Unit,
    /** Keeps a recording nothing could be recognised in because of an error; throws when it can't. */
    private val keepRecording: suspend (FloatArray, Mode) -> Unit,
    private val recordError: (Throwable) -> Unit,
    /** Keeps a finished text the field can no longer take, e.g. on the clipboard. */
    private val keep: (String) -> Unit,
    /** Shared by all keyboards of the process, so the next one can say what the last one kept. */
    private val pending: PendingHint = PendingHint(),
    private val cpu: CoroutineDispatcher = Dispatchers.Default,
) {
    /** A hint about a text or a recording kept while no field was open; shown in the next field. */
    class PendingHint {
        var hint: Hint? = null
    }

    private val _state = MutableStateFlow(KeyboardState())
    val state: StateFlow<KeyboardState> = _state.asStateFlow()

    private val gesture = MicGesture()
    private var field: Field? = null

    /** The user tapped a Modus in this field; then nothing else changes it. */
    private var modeTapped = false

    /** Changes whenever the keyboard moves to another field; a restart of the same field keeps it. */
    private var fieldToken = Any()

    /** The microphone being opened for the current press; its result is the hint when that failed. */
    private var opening: Deferred<Hint?>? = null

    /** Head start for the on-device model; cancelled when the Diktat is dropped. */
    private var preparing: Job? = null

    /** Completed by a tap on the mic while the Schreibschritt runs. */
    private var skip: CompletableDeferred<Unit>? = null

    /** Changes with every recording, so one that is over can't end the next. */
    private var recording = Any()

    /**
     * The keyboard opened in [field]. On a [restarting] field a tapped Modus stays and a recording
     * goes on, unless it has become a field that takes no dictation.
     */
    fun enter(field: Field, restarting: Boolean) {
        val goesOn = restarting && this.field?.app == field.app && FieldPolicy.allowsDictation(field.inputType)
        if (!goesOn) stopListening()
        if (!restarting) {
            fieldToken = Any()
            modeTapped = false
        }
        this.field = field
        val allowed = FieldPolicy.allowsDictation(field.inputType)
        val current = settings()
        _state.update {
            it.copy(
                dictationAllowed = allowed,
                hint = pending.hint,
                modes = current.modes,
                mode = (if (restarting) Mode.find(it.mode.id, current.customModes) else null)
                    ?: ModeSelection.forApp(field.app, current.appModes, current.defaultMode),
            )
        }
        pending.hint = null
        if (allowed) warmUp()
    }

    /** The settings changed, or were only read after the first field had opened. */
    fun settingsChanged() {
        val field = field ?: return
        val current = settings()
        _state.update {
            it.copy(
                modes = current.modes,
                mode = when {
                    // A Diktat under way ends in the Modus it was started in.
                    it.phase != Phase.IDLE -> it.mode
                    else -> (if (modeTapped) Mode.find(it.mode.id, current.customModes) else null)
                        ?: ModeSelection.forApp(field.app, current.appModes, current.defaultMode)
                },
            )
        }
    }

    /** The keyboard closed: a recording is dropped. */
    fun leave() {
        stopListening()
        field = null
        fieldToken = Any()
    }

    fun press(atMillis: Long) = handle(gesture.press(atMillis))

    fun release(atMillis: Long) = handle(gesture.release(atMillis))

    /** A tapped Modus pill. While listening, the on-device model gets ready for the new Modus instead. */
    fun select(mode: Mode) {
        modeTapped = true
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
            // Still writing the last text. During the Schreibschritt the tap means "verbatim, now";
            // while recognising there is nothing to skip to yet.
            skip?.complete(Unit)
            gesture.cancel()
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
        val current = Any().also { recording = it }
        opening = scope.async {
            val failure = when {
                !modelReady() -> Hint(R.string.need_model, AppTarget.SETUP)
                !microphone.start(onLimit = { scope.launch { limitReached(current) } }) -> Hint(R.string.mic_unavailable)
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

    /** The recording is as long as it may be: write what there is instead of listening in vain. */
    private fun limitReached(ended: Any) {
        if (ended !== recording || _state.value.phase != Phase.LISTENING) return
        gesture.cancel()
        finishListening(Hint(R.string.time_limit))
    }

    /** [done] is shown when everything went well. */
    private fun finishListening(done: Hint? = null) {
        if (_state.value.phase != Phase.LISTENING) return
        val opened = opening ?: return
        opening = null
        val token = fieldToken
        val mode = _state.value.mode
        _state.update { it.copy(phase = Phase.WORKING) }
        writing.launch {
            val hint = try {
                opened.await() ?: transcribeAndInsert(token, mode) ?: done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A bug in the Nachbearbeitung or our own code must not take the keyboard down.
                recordError(e)
                Hint(R.string.recognition_failed)
            }
            when {
                hint == null -> _state.update { it.copy(phase = Phase.IDLE) }
                // What was kept concerns the user wherever they are now; with no field open, the next one says it.
                hint.text == R.string.text_on_clipboard || hint.target == AppTarget.DICTATIONS -> if (field != null) show(hint) else {
                    pending.hint = hint
                    _state.update { it.copy(phase = Phase.IDLE) }
                }
                // In another field by now: any other hint there would be about something else.
                token === fieldToken -> show(hint)
                else -> _state.update { it.copy(phase = Phase.IDLE) }
            }
        }
    }

    /** Recognises the recording and inserts its Klartext. Returns the hint to show, if any. */
    private suspend fun transcribeAndInsert(token: Any, mode: Mode): Hint? {
        val samples = microphone.stop()
        val accidental = withContext(cpu) { HallucinationFilter.isAccidentalRecording(samples, SpeechRecognizer.SAMPLE_RATE) }
        val raw = try {
            val recognizer = recognizer() ?: return when {
                !accidental && kept(samples, mode) -> Hint(R.string.need_model_kept, AppTarget.DICTATIONS)
                else -> Hint(R.string.need_model, AppTarget.SETUP)
            }
            if (accidental) return Hint(R.string.nothing_heard)
            recognizer.transcribe(samples)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordError(e)
            return when {
                !accidental && kept(samples, mode) -> Hint(R.string.recognition_failed_kept, AppTarget.DICTATIONS)
                else -> Hint(R.string.recognition_failed)
            }
        }
        val heard = when (val heard = withContext(cpu) { HallucinationFilter.heard(raw, samples, SpeechRecognizer.SAMPLE_RATE) }) {
            is Heard.Text -> heard.text
            Heard.Nothing -> return Hint(R.string.nothing_heard)
            // Someone spoke, so what they said isn't thrown away for looking invented.
            is Heard.OnlyCredits -> return when {
                kept(samples, mode) -> Hint(R.string.recognition_failed_kept, AppTarget.DICTATIONS)
                else -> Hint(R.string.recognition_failed)
            }
        }
        val (polished, verbatim) = write(heard, mode) ?: return Hint(R.string.nothing_heard)
        // Only into the field it was dictated in (also after that field restarted): never into another
        // chat the user has moved on to. There it is kept instead, so a slow Schreibschritt loses nothing.
        val stillThere = field?.takeIf { token === fieldToken }
        val text = if (stillThere == null) {
            polished.text.also(keep)
        } else {
            val before = stillThere.textBefore(CONTEXT_CHARS)
            val after = stillThere.textAfter(CONTEXT_CHARS)
            InsertionFitter.fit(polished.text, before = before.orEmpty(), after = after.orEmpty()).also { fitted ->
                // Room to keep typing, as in Blitztext only in multi-line fields: a search, address
                // or form field wants no trailing space.
                val insertion = if (FieldPolicy.isMultiLine(stillThere.inputType)) {
                    InsertionFitter.appendingSpaceAtFieldEnd(fitted, before, after, stillThere.hasSelection)
                } else {
                    fitted
                }
                stillThere.insert(insertion)
            }
        }
        // A Rückfall inserted the verbatim text, so that is what the Verlauf keeps.
        if (settings().historyEnabled) {
            try {
                remember(text, if (verbatim || polished.fallback != null) Mode.WOERTLICH else mode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The text is in the field. Saying it failed would only make the user dictate it again.
                recordError(e)
            }
        }
        if (stillThere == null) return Hint(R.string.text_on_clipboard)
        return polished.fallback?.hint()
    }

    /** Whether the recording is safe for another try in the app; only then the hint may promise it. */
    private suspend fun kept(samples: FloatArray, mode: Mode): Boolean = try {
        keepRecording(samples, mode)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Disk full, for example: the keyboard goes on as if there were no keeping.
        recordError(e)
        false
    }

    /**
     * The Schreibschritt, which can take many seconds on the phone. A tap on the mic meanwhile
     * cancels it and takes the verbatim text instead; the second value says that happened.
     */
    private suspend fun write(heard: String, mode: Mode): Pair<Polished, Boolean>? {
        if (!mode.needsProvider) return klartext.of(heard, mode)?.let { it to false }
        val skipped = CompletableDeferred<Unit>()
        skip = skipped
        _state.update { it.copy(skippable = true) }
        try {
            return coroutineScope {
                val rewrite = async { klartext.of(heard, mode) }
                select {
                    rewrite.onAwait { polished -> polished?.let { it to false } }
                    skipped.onAwait {
                        rewrite.cancel()
                        klartext.of(heard, Mode.WOERTLICH)?.let { it to true }
                    }
                }
            }
        } finally {
            skip = null
            _state.update { it.copy(skippable = false) }
        }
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
