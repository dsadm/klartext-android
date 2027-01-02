package de.dsadm.klartext.share

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.data.ErrorRecorder
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.data.DictationSettings
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.stt.file.FileTranscription
import de.dsadm.klartext.stt.file.TranscriptionProgress
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.stt.model.ModelFiles
import de.dsadm.klartext.text.Fallback
import de.dsadm.klartext.text.Klartext
import de.dsadm.klartext.text.Polished
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** What the share screen shows. */
sealed interface ShareZustand {
    data object Checking : ShareZustand
    /** The shared item has no audio file Klartext can open. */
    data object NoAudio : ShareZustand
    /** Parakeet is missing; that is set up in the app. */
    data object NeedsSpeechModel : ShareZustand
    /** The small pause detection model is missing; the screen asks before it downloads. */
    data class NeedsVad(val status: ModelStatus, val totalBytes: Long) : ShareZustand
    data class Working(val progress: TranscriptionProgress?) : ShareZustand
    data class Failed(val reason: FileTranscription.Failure) : ShareZustand
    data object NothingHeard : ShareZustand
    /** [text] is null while the chosen [mode] is still being rewritten. */
    data class Ready(
        val mode: Mode,
        val text: String?,
        val fallback: Fallback? = null,
        /** The provider is "Auf dem Gerät": the text does not leave the phone either. */
        val onDevice: Boolean = false,
        /** Every mode to choose from, the user's own last. */
        val modes: List<Mode> = Mode.builtIn,
    ) : ShareZustand
}

/**
 * Turns a shared voice message into text on the device, then lets the user pick a mode.
 * Each mode is rewritten at most once; switching back shows the earlier result.
 */
@HiltViewModel
class ShareViewModel @Inject constructor(
    private val audio: SharedAudio,
    private val speechModel: ModelFiles,
    private val settings: SettingsRepository,
    private val klartext: Klartext,
    private val history: HistoryStore,
    private val crashLog: ErrorRecorder,
) : ViewModel() {
    private val _zustand = MutableStateFlow<ShareZustand>(ShareZustand.Checking)
    val zustand: StateFlow<ShareZustand> = _zustand.asStateFlow()

    private val vadStore get() = audio.vad
    private var source: AudioSource? = null
    private var started = false
    private var heard: String? = null
    private val results = mutableMapOf<Mode, Polished>()
    private val saved = mutableSetOf<String>()
    private var transcribeJob: Job? = null
    private var rewriteJob: Job? = null
    private var vadJob: Job? = null
    /** The user went to the setup or the provider settings; coming back retries. */
    private var awayToFix = false
    /** Modes and provider as last read; refreshed while the screen is open. */
    private var current = DictationSettings()

    init {
        viewModelScope.launch { settings.settings.collect { current = it } }
    }

    /** Called by the activity with the shared file; later calls (after rotation) are ignored. */
    fun start(shared: Uri?) = startWith(shared?.let(audio::open))

    /** [start] without the Uri, which can't be made on the JVM; for tests. */
    internal fun startWith(shared: AudioSource?) {
        if (started) return
        started = true
        source = shared
        if (shared == null) {
            _zustand.value = ShareZustand.NoAudio
            return
        }
        prepare()
    }

    /**
     * Called when the screen comes back, e.g. from the setup or the provider settings: re-checks a
     * missing model, and rewrites again where a provider mode had fallen back. Other failures stay.
     */
    fun retry() {
        if (!awayToFix) return
        awayToFix = false
        if (source == null) return
        val ready = _zustand.value
        if (ready is ShareZustand.Ready && results.values.any { it.fallback != null }) {
            results.entries.removeAll { it.value.fallback != null }
            show(ready.mode)
            return
        }
        if (ready == ShareZustand.NeedsSpeechModel) prepare()
    }

    /** The screen opens the setup or the provider settings to fix something; see [retry]. */
    fun leavingToFix() {
        awayToFix = true
    }

    private fun prepare() {
        viewModelScope.launch {
            // Both checks look at files on disk.
            val (speechReady, vadReady) = withContext(Dispatchers.IO) { speechModel.isReady to vadStore.isReady }
            when {
                !speechReady -> _zustand.value = ShareZustand.NeedsSpeechModel
                !vadReady -> {
                    _zustand.value = ShareZustand.NeedsVad(vadStore.status.value, vadStore.totalBytes)
                    followVad()
                }
                else -> transcribe()
            }
        }
    }

    /** The user agreed to the download. */
    fun loadVad() {
        viewModelScope.launch {
            vadStore.startDownload()
            followVad()
        }
    }

    private fun followVad() {
        if (vadJob?.isActive == true) return
        vadJob = viewModelScope.launch {
            vadStore.observe().collect { status ->
                if (_zustand.value !is ShareZustand.NeedsVad) return@collect
                if (status == ModelStatus.Ready) {
                    transcribe()
                } else {
                    _zustand.value = ShareZustand.NeedsVad(status, vadStore.totalBytes)
                }
            }
        }
    }

    private fun transcribe() {
        val source = source ?: return
        transcribeJob?.cancel()
        _zustand.value = ShareZustand.Working(null)
        transcribeJob = viewModelScope.launch {
            try {
                source.transcribe().collect { step ->
                    when (step) {
                        is FileTranscription.Working -> _zustand.value = ShareZustand.Working(step.progress)
                        is FileTranscription.Failed -> when (step.reason) {
                            // A model went missing meanwhile: offer to load it again instead of a dead end.
                            FileTranscription.Failure.SPEECH_MODEL_MISSING, FileTranscription.Failure.VAD_MODEL_MISSING -> prepare()
                            else -> _zustand.value = ShareZustand.Failed(step.reason)
                        }
                        is FileTranscription.Done -> {
                            heard = step.text
                            current = settings.settings.first()
                            show(Mode.WOERTLICH)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: OutOfMemoryError) {
                // The decoded audio did not fit into this phone's memory: in effect too long.
                _zustand.value = ShareZustand.Failed(FileTranscription.Failure.TOO_LONG)
            } catch (e: Exception) {
                crashLog.record(e)
                _zustand.value = ShareZustand.Failed(FileTranscription.Failure.CORRUPT)
            }
        }
    }

    /** Shows [mode], rewriting the text once if needed. */
    fun show(mode: Mode) {
        val heard = heard ?: return
        val onDevice = current.provider?.kind == ProviderKind.ON_DEVICE
        val modes = current.modes
        results[mode]?.let {
            _zustand.value = ShareZustand.Ready(mode, it.text, it.fallback, onDevice, modes)
            return
        }
        _zustand.value = ShareZustand.Ready(mode, text = null, onDevice = onDevice, modes = modes)
        rewriteJob?.cancel()
        rewriteJob = viewModelScope.launch {
            try {
                val polished = klartext.of(heard, mode)
                if (polished == null) {
                    _zustand.value = ShareZustand.NothingHeard
                    return@launch
                }
                results[mode] = polished
                _zustand.update { if (it is ShareZustand.Ready && it.mode == mode) it.copy(text = polished.text, fallback = polished.fallback) else it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Klartext turns every Schreibschritt problem into a Rückfall; what is left is a bug
                // in the Nachbearbeitung, which would hit every mode alike.
                crashLog.record(e)
                _zustand.value = ShareZustand.NothingHeard
            }
        }
    }

    /** The text was copied or shared on: keep it in the history like an inserted dictation. */
    fun used() {
        val ready = _zustand.value as? ShareZustand.Ready ?: return
        val text = ready.text ?: return
        if (!saved.add(text)) return
        viewModelScope.launch {
            if (settings.settings.first().historyEnabled) {
                settings.failures.attemptQuietly { history.add(text, HistoryEntry.Source.SHARE, ready.mode) }
            }
        }
    }
}
