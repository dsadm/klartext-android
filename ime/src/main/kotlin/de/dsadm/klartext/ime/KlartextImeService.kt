package de.dsadm.klartext.ime

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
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
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.ime.MicGesture.Action
import de.dsadm.klartext.ime.ui.KeyboardActions
import de.dsadm.klartext.ime.ui.KeyboardContent
import de.dsadm.klartext.ime.ui.KeyboardState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * The dictation keyboard. Hosts Compose, so it provides the lifecycle, saved-state and
 * view-model owners an Activity would normally provide.
 */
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

    private val state = MutableStateFlow(KeyboardState())
    private val gesture = MicGesture()

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    override fun onCreateInputView(): View {
        window.window?.let { imeWindow ->
            imeWindow.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            imeWindow.decorView.setViewTreeLifecycleOwner(this)
            imeWindow.decorView.setViewTreeSavedStateRegistryOwner(this)
            imeWindow.decorView.setViewTreeViewModelStoreOwner(this)
        }
        return ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@KlartextImeService)
            setViewTreeSavedStateRegistryOwner(this@KlartextImeService)
            setViewTreeViewModelStoreOwner(this@KlartextImeService)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(this@KlartextImeService))
            setContent {
                val current by state.collectAsStateWithLifecycle()
                KlartextTheme(darkTheme = true) {
                    KeyboardContent(current, this@KlartextImeService)
                }
            }
        }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        stopListening()
        state.update {
            it.copy(dictationAllowed = FieldPolicy.allowsDictation(info.inputType), message = null)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopListening()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        super.onDestroy()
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

    // endregion

    private val inputMethodManager: InputMethodManager
        get() = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

    private fun handle(action: Action) {
        when (action) {
            Action.START -> if (state.value.dictationAllowed) {
                state.update { it.copy(phase = KeyboardState.Phase.LISTENING, message = null) }
            } else {
                gesture.cancel()
            }
            Action.STOP -> state.update { it.copy(phase = KeyboardState.Phase.IDLE) }
            Action.NONE -> Unit
        }
    }

    private fun stopListening() {
        gesture.cancel()
        state.update { it.copy(phase = KeyboardState.Phase.IDLE) }
    }
}
