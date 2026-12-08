package de.dsadm.klartext.share

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.Providers
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.data.CrashLog
import de.dsadm.klartext.data.HistoryStore
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.ime.Fallback
import de.dsadm.klartext.ime.Polished
import de.dsadm.klartext.ime.TranscriptPolisher
import de.dsadm.klartext.stt.file.AudioFileTranscriber
import de.dsadm.klartext.stt.file.FileTranscription
import de.dsadm.klartext.stt.file.TranscriptionProgress
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.stt.model.ModelStore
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
    data class Ready(val mode: Mode, val text: String?, val fallback: Fallback? = null) : ShareZustand
}

/**
 * Turns a shared voice message into text on the device, then lets the user pick a mode.
 * Each mode is rewritten at most once; switching back shows the earlier result.
 */
@HiltViewModel
class ShareViewModel @Inject constructor(
    private val transcriber: AudioFileTranscriber,
    private val speechModel: ModelStore,
    private val settings: SettingsRepository,
    private val providers: Providers,
    private val history: HistoryStore,
    private val crashLog: CrashLog,
) : ViewModel() {
    private val _zustand = MutableStateFlow<ShareZustand>(ShareZustand.Checking)
    val zustand: StateFlow<ShareZustand> = _zustand.asStateFlow()

    private val vadStore get() = transcriber.vadStore
    private var uri: Uri? = null
    private var started = false
    private var heard: String? = null
    private var polisher: TranscriptPolisher? = null
    private val results = mutableMapOf<Mode, Polished>()
    private val saved = mutableSetOf<String>()
    private var transcribeJob: Job? = null
    private var rewriteJob: Job? = null
    private var vadJob: Job? = null

    /** Called by the activity with the shared file; later calls (after rotation) are ignored. */
    fun start(shared: Uri?) {
        if (started) return
        started = true
        uri = shared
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
        if (uri == null) return
        val ready = _zustand.value
        if (ready is ShareZustand.Ready && results.values.any { it.fallback != null }) {
            polisher = null
            results.entries.removeAll { it.value.fallback != null }
            show(ready.mode)
            return
        }
        if (ready == ShareZustand.NeedsSpeechModel) prepare()
    }

    private fun prepare() {
        when {
            !speechModel.isReady -> _zustand.value = ShareZustand.NeedsSpeechModel
            !vadStore.isReady -> {
                _zustand.value = ShareZustand.NeedsVad(vadStore.status.value, vadStore.spec.totalBytes)
                followVad()
            }
            else -> transcribe()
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
                    _zustand.value = ShareZustand.NeedsVad(status, vadStore.spec.totalBytes)
                }
            }
        }
    }

    private fun transcribe() {
        val uri = uri ?: return
        transcribeJob?.cancel()
        _zustand.value = ShareZustand.Working(null)
        transcribeJob = viewModelScope.launch {
            try {
                transcriber.transcribe(uri).collect { step ->
                    when (step) {
                        is FileTranscription.Working -> _zustand.value = ShareZustand.Working(step.progress)
                        is FileTranscription.Failed -> when (step.reason) {
                            // A model went missing meanwhile: offer to load it again instead of a dead end.
                            FileTranscription.Failure.SPEECH_MODEL_MISSING, FileTranscription.Failure.VAD_MODEL_MISSING -> prepare()
                            else -> _zustand.value = ShareZustand.Failed(step.reason)
                        }
                        is FileTranscription.Done -> {
                            heard = step.text
                            show(Mode.WOERTLICH)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                crashLog.record(e)
                _zustand.value = ShareZustand.Failed(FileTranscription.Failure.CORRUPT)
            }
        }
    }

    /** Shows [mode], rewriting the text once if needed. */
    fun show(mode: Mode) {
        val heard = heard ?: return
        results[mode]?.let {
            _zustand.value = ShareZustand.Ready(mode, it.text, it.fallback)
            return
        }
        _zustand.value = ShareZustand.Ready(mode, text = null)
        rewriteJob?.cancel()
        rewriteJob = viewModelScope.launch {
            try {
                val polished = polisher().polish(heard, mode)
                if (polished == null) {
                    _zustand.value = ShareZustand.NothingHeard
                    return@launch
                }
                results[mode] = polished
                _zustand.update { if (it is ShareZustand.Ready && it.mode == mode) ShareZustand.Ready(mode, polished.text, polished.fallback) else it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep what the user already has; a bug in rewriting must not lose the transcript.
                crashLog.record(e)
                val verbatim = results[Mode.WOERTLICH]?.text
                _zustand.value = if (verbatim != null) {
                    ShareZustand.Ready(mode, verbatim, Fallback.Provider(ProviderError.BadResponse))
                } else {
                    ShareZustand.NothingHeard
                }
            }
        }
    }

    private suspend fun polisher(): TranscriptPolisher = polisher ?: run {
        val current = settings.settings.first()
        // Reading the key decrypts it with the Android Keystore; keep that off the main thread.
        val rewriter = current.provider?.let { config ->
            withContext(Dispatchers.IO) { providers.rewriter(config, swissSpelling = current.germanVariant.isSwiss(), lockerEmojis = current.lockerEmojis) }
        }
        TranscriptPolisher(current, rewriter).also { polisher = it }
    }

    /** The text was copied or shared on: keep it in the history like an inserted dictation. */
    fun used() {
        val ready = _zustand.value as? ShareZustand.Ready ?: return
        val text = ready.text ?: return
        if (!saved.add(text)) return
        viewModelScope.launch {
            if (settings.settings.first().historyEnabled) history.add(text, HistoryEntry.Source.SHARE, ready.mode)
        }
    }
}
