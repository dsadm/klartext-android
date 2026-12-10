package de.dsadm.klartext.ime

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.ai.Providers
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.data.CrashLog
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.core.ModeSelection
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import de.dsadm.klartext.stt.AudioRecorder
import de.dsadm.klartext.stt.RecognizerProvider
import de.dsadm.klartext.stt.meeting.MeetingRecording
import de.dsadm.klartext.stt.model.ModelStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import android.content.Intent
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.ime.MicGesture.Action
import de.dsadm.klartext.ime.ui.KeyboardActions
import de.dsadm.klartext.ime.ui.KeyboardContent
import de.dsadm.klartext.ime.ui.AppTarget
import de.dsadm.klartext.ime.ui.Hint
import de.dsadm.klartext.ime.ui.KeyboardState
import de.dsadm.klartext.ime.ui.keepsScreenOn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * The dictation keyboard. Hosts Compose, so it provides the lifecycle, saved-state and
 * view-model owners an Activity would normally provide.
 */
@AndroidEntryPoint
class KlartextImeService :
    InputMethodService(),
    LifecycleOwner,
    SavedStateRegistryOwner,
    ViewModelStoreOwner,
    KeyboardActions {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    @Inject lateinit var modelStore: ModelStore
    @Inject lateinit var recognizers: RecognizerProvider
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var providers: Providers
    @Inject lateinit var crashLog: CrashLog
    @Inject lateinit var history: HistoryStore

    private val settings by lazy {
        settingsRepository.settings.stateIn(lifecycleScope, SharingStarted.Eagerly, DictationSettings())
    }

    private val state = MutableStateFlow(KeyboardState())
    private val gesture = MicGesture()
    private val recorder by lazy { AudioRecorder(this) }
    private var work: Job? = null

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        settings // start reading the settings early so the first field already gets its mode
        // Old history entries go after seven days even if the app itself is never opened.
        lifecycleScope.launch {
            if (settingsRepository.current().historyEnabled) history.refresh() else history.clear()
        }
    }

    override fun onCreateInputView(): View {
        window.window?.let { imeWindow ->
            imeWindow.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            imeWindow.decorView.setViewTreeLifecycleOwner(this)
            imeWindow.decorView.setViewTreeSavedStateRegistryOwner(this)
            imeWindow.decorView.setViewTreeViewModelStoreOwner(this)
        }
        return ComposeView(this).apply {
            val inputView = this
            setViewTreeLifecycleOwner(this@KlartextImeService)
            setViewTreeSavedStateRegistryOwner(this@KlartextImeService)
            setViewTreeViewModelStoreOwner(this@KlartextImeService)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(this@KlartextImeService))
            setContent {
                val current by state.collectAsStateWithLifecycle()
                SideEffect { inputView.keepScreenOn = current.phase.keepsScreenOn }
                KlartextTheme(darkTheme = true) {
                    KeyboardContent(current, this@KlartextImeService)
                }
            }
        }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        moveLifecycle(Lifecycle.Event.ON_RESUME)
        stopListening()
        val allowed = FieldPolicy.allowsDictation(info.inputType)
        val current = settings.value
        state.update {
            it.copy(
                dictationAllowed = allowed,
                hint = null,
                // A pill tapped in this field stays when the field restarts (e.g. after sending).
                mode = if (restarting) it.mode else ModeSelection.forApp(info.packageName, current.appModes, current.defaultMode),
            )
        }
        if (allowed) warmUp()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopListening()
        moveLifecycle(Lifecycle.Event.ON_PAUSE)
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        // super.onDestroy() still calls onFinishInputView(), which moves the lifecycle to PAUSED and
        // stops a running recording; so only mark the lifecycle destroyed afterwards.
        super.onDestroy()
        recorder.close()
        moveLifecycle(Lifecycle.Event.ON_DESTROY)
        store.clear()
    }

    /** Lifecycle moves are ignored once destroyed: Android may call view callbacks during teardown. */
    private fun moveLifecycle(event: Lifecycle.Event) {
        if (lifecycleRegistry.currentState == Lifecycle.State.DESTROYED) return
        lifecycleRegistry.handleLifecycleEvent(event)
    }

    // region KeyboardActions

    override fun onModeSelected(mode: Mode) = state.update { it.copy(mode = mode) }

    override fun onMicPressed(atMillis: Long) = handle(gesture.press(atMillis))

    override fun onMicReleased(atMillis: Long) = handle(gesture.release(atMillis))

    override fun onSpace() {
        currentInputConnection?.commitText(" ", 1)
    }

    override fun onDelete() {
        val connection = currentInputConnection ?: return
        val selected = connection.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            connection.commitText("", 1)
        } else {
            // A key event deletes a whole character, also emoji made of several code units.
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
    }

    override fun onSwitchKeyboard() {
        val switched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToPreviousInputMethod()
        } else {
            val token = window.window?.attributes?.token
            @Suppress("DEPRECATION")
            token != null && inputMethodManager.switchToLastInputMethod(token)
        }
        if (!switched) inputMethodManager.showInputMethodPicker()
    }

    override fun onMessageClick() {
        val target = state.value.hint?.target ?: return
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return
        startActivity(
            intent
                .putExtra(AppTarget.EXTRA, target.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }

    // endregion

    private val inputMethodManager: InputMethodManager
        get() = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

    private fun handle(action: Action) {
        when (action) {
            Action.START -> startListening()
            Action.STOP -> finishListening()
            Action.NONE -> Unit
        }
    }

    private fun startListening() {
        if (state.value.phase == KeyboardState.Phase.WORKING) {
            gesture.cancel() // still writing the last text; ignore the press
            return
        }
        val blocker = when {
            !state.value.dictationAllowed -> Hint(R.string.password_field)
            !recorder.hasPermission() -> Hint(R.string.need_microphone, AppTarget.SETUP)
            // A meeting runs in this same process. Android would let both record and silence one of
            // them, so the keyboard steps back and says the microphone is busy.
            MeetingRecording.isActive -> Hint(R.string.mic_unavailable)
            else -> null
        }
        if (blocker != null) {
            gesture.cancel()
            show(blocker)
            return
        }
        // Show "listening" at once. The model check reads the disk and opening the microphone talks
        // to the audio server; both can take a moment and must not freeze the keyboard.
        state.update { it.copy(phase = KeyboardState.Phase.LISTENING, hint = null) }
        opening = lifecycleScope.async {
            val failure = when {
                !withContext(Dispatchers.IO) { modelStore.isReady } -> Hint(R.string.need_model, AppTarget.SETUP)
                !recorder.start() -> Hint(R.string.mic_unavailable)
                else -> null
            }
            if (failure != null) {
                preparing?.cancel()
                gesture.cancel()
                // Released meanwhile: finishListening() shows the hint once it has waited for us.
                if (state.value.phase == KeyboardState.Phase.LISTENING) show(failure)
            }
            failure
        }
        prepareRewrite()
    }

    /** The microphone being opened for the current press; its result is the hint when that failed. */
    private var opening: Deferred<Hint?>? = null

    /**
     * The on-device model needs seconds to load and read the mode's instruction; do that while the
     * user still speaks, so only the dictation itself is left when they stop.
     */
    private fun prepareRewrite() {
        val current = settings.value
        val config = current.provider?.takeIf { it.kind == ProviderKind.ON_DEVICE } ?: return
        val mode = state.value.mode
        if (!mode.needsProvider) return
        preparing?.cancel()
        preparing = lifecycleScope.launch(Dispatchers.Default) {
            try {
                providers.rewriter(config, swissSpelling = current.germanVariant.isSwiss(), lockerEmojis = current.lockerEmojis)
                    .prepare(mode, current.dictionary.terms)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                crashLog.record(e)
            }
        }
    }

    private fun finishListening() {
        if (state.value.phase != KeyboardState.Phase.LISTENING) return
        val opened = opening ?: return
        opening = null
        state.update { it.copy(phase = KeyboardState.Phase.WORKING) }
        work = lifecycleScope.launch {
            try {
                opened.await()?.let { failure ->
                    show(failure)
                    return@launch
                }
                val samples = recorder.stop()
                val recognizer = withContext(Dispatchers.IO) { recognizers.get() } ?: run {
                    show(Hint(R.string.need_model, AppTarget.SETUP))
                    return@launch
                }
                val connection = currentInputConnection
                val before = connection?.getTextBeforeCursor(CONTEXT_CHARS, 0)?.toString().orEmpty()
                val after = connection?.getTextAfterCursor(CONTEXT_CHARS, 0)?.toString().orEmpty()
                val current = settings.value
                // Reading the key decrypts it with the Android Keystore; keep that off the main thread.
                val rewriter = current.provider?.let { config ->
                    withContext(Dispatchers.IO) { providers.rewriter(config, swissSpelling = current.germanVariant.isSwiss(), lockerEmojis = current.lockerEmojis) }
                }
                val result = DictationPipeline(recognizer, current, rewriter).run(samples, before, after, mode = state.value.mode)
                when (result) {
                    is DictationPipeline.Result.Insert -> {
                        currentInputConnection?.commitText(result.text, 1)
                        if (current.historyEnabled) history.add(result.text, HistoryEntry.Source.KEYBOARD, state.value.mode)
                        val fallback = result.fallback
                        if (fallback != null) {
                            show(fallback.hint())
                        } else {
                            state.update { it.copy(phase = KeyboardState.Phase.IDLE) }
                        }
                    }
                    DictationPipeline.Result.NothingHeard -> show(Hint(R.string.nothing_heard))
                    DictationPipeline.Result.RecognitionFailed -> show(Hint(R.string.recognition_failed))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A bug in post-processing or rewriting must not take the keyboard down.
                crashLog.record(e)
                show(Hint(R.string.recognition_failed))
            }
        }
    }

    private fun show(hint: Hint) {
        state.update { it.copy(phase = KeyboardState.Phase.IDLE, hint = hint) }
    }

    /** Loading the model takes a few seconds; start it as soon as the keyboard opens. */
    private fun warmUp() {
        lifecycleScope.launch(Dispatchers.Default) {
            // A failed warm-up is retried by the first dictation; keep a note so it shows in the crash report.
            try {
                recognizers.get()?.warmUp()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                crashLog.record(e)
            }
        }
    }

    /** Head start for the on-device model; cancelled when the dictation is dropped. */
    private var preparing: Job? = null

    private fun stopListening() {
        preparing?.cancel()
        gesture.cancel()
        opening?.let {
            it.cancel()
            opening = null
            recorder.cancel() // queued behind a start that is already under way
        }
        if (state.value.phase == KeyboardState.Phase.LISTENING) {
            state.update { it.copy(phase = KeyboardState.Phase.IDLE) }
        }
    }

    private companion object {
        const val CONTEXT_CHARS = 200
    }
}
