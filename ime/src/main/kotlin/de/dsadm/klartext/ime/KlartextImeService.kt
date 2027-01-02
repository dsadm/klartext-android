package de.dsadm.klartext.ime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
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
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.data.CrashLog
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.data.KeptDictations
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.data.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import de.dsadm.klartext.stt.AudioRecorder
import de.dsadm.klartext.stt.RecognizerProvider
import de.dsadm.klartext.stt.meeting.MeetingRecording
import de.dsadm.klartext.stt.model.ModelStore
import de.dsadm.klartext.text.Klartext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import android.content.Intent
import android.widget.Toast
import android.content.res.Configuration
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.ime.ui.KeyboardActions
import de.dsadm.klartext.ime.ui.KeyboardContent
import de.dsadm.klartext.ime.ui.AppTarget
import de.dsadm.klartext.ime.ui.keepsScreenOn
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope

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
    @Inject lateinit var klartext: Klartext
    @Inject lateinit var crashLog: CrashLog
    @Inject lateinit var history: HistoryStore
    @Inject lateinit var keptDictations: KeptDictations

    private val settings by lazy {
        settingsRepository.settings.stateIn(lifecycleScope, SharingStarted.Eagerly, DictationSettings())
    }

    private var configurationChanging = false

    private val recorder by lazy { AudioRecorder(this) }

    private val diktat by lazy {
        Diktat(
            scope = lifecycleScope,
            writing = writing,
            microphone = recorder,
            modelReady = { withContext(Dispatchers.IO) { modelStore.isReady } },
            recognizer = { withContext(Dispatchers.IO) { recognizers.get() } },
            meetingRunning = { MeetingRecording.isActive },
            settings = { settings.value },
            klartext = klartext,
            remember = { text, mode -> history.add(text, HistoryEntry.Source.KEYBOARD, mode) },
            keepRecording = { samples, mode -> keptDictations.keep(samples, mode.id) },
            recordError = crashLog::record,
            keep = ::keepOnClipboard,
            pending = pendingHint,
        )
    }

    /** A finished text whose field is gone. Marked sensitive: Android shows no preview of dictated text. */
    private fun keepOnClipboard(text: String) {
        val clip = ClipData.newPlainText("Klartext", text).apply {
            description.extras = android.os.PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        applicationContext.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
        // The user has moved on to another keyboard, which can't show our hint.
        if (lifecycleRegistry.currentState == Lifecycle.State.DESTROYED) {
            Toast.makeText(applicationContext, R.string.text_on_clipboard, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        // Read early so the first field already gets its mode; if it was faster, it gets it now.
        lifecycleScope.launch { settings.collect { diktat.settingsChanged() } }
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
                val current by diktat.state.collectAsStateWithLifecycle()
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
        diktat.enter(EditorField(info, currentInputConnection), restarting || configurationChanging)
        // Kept recordings go after a day even if the app is never opened and this service lives on.
        lifecycleScope.launch { keptDictations.refresh() }
    }

    /** Rotating rebuilds the keyboard in here and opens it as if in a new field, though it is the same one. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        configurationChanging = true
        try {
            super.onConfigurationChanged(newConfig)
        } finally {
            configurationChanging = false
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        diktat.leave()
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

    override fun onModeSelected(mode: Mode) = diktat.select(mode)

    override fun onMicPressed(atMillis: Long) = diktat.press(atMillis)

    override fun onMicReleased(atMillis: Long) = diktat.release(atMillis)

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
        val target = diktat.state.value.hint?.target ?: return
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return
        startActivity(
            intent
                .putExtra(AppTarget.EXTRA, target.name)
                // SINGLE_TOP: an open app stays as it is, with its draft or running summary, and only gets the page on top.
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    // endregion

    private val inputMethodManager: InputMethodManager
        get() = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

    private companion object {
        /** Not [lifecycleScope]: Android destroys this service as soon as the user switches keyboards. */
        val writing = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val pendingHint = Diktat.PendingHint()
    }

    /** The field the keyboard opened in, around the connection valid for it. */
    private class EditorField(info: EditorInfo, private val connection: InputConnection?) : Field {
        override val app: String? = info.packageName
        override val inputType: Int = info.inputType
        override fun textBefore(max: Int) = connection?.getTextBeforeCursor(max, 0)?.toString()
        override fun textAfter(max: Int) = connection?.getTextAfterCursor(max, 0)?.toString()
        override val hasSelection get() = !connection?.getSelectedText(0).isNullOrEmpty()
        override fun insert(text: String) {
            connection?.commitText(text, 1)
        }
    }
}
