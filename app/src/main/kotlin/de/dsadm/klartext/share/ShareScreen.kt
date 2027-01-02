package de.dsadm.klartext.share

import android.content.ClipData
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.designsystem.KlartextShapes
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.ime.hint
import de.dsadm.klartext.ime.ui.AppTarget
import de.dsadm.klartext.stt.file.FileTranscription.Failure
import de.dsadm.klartext.stt.file.TranscriptionProgress
import de.dsadm.klartext.stt.file.TranscriptionStage
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.text.Fallback
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold
import de.dsadm.klartext.ui.common.modeLabel
import de.dsadm.klartext.ui.common.modelStatusText
import kotlinx.coroutines.launch

@Composable
fun ShareScreen(
    viewModel: ShareViewModel,
    onClose: () -> Unit,
    onOpen: (AppTarget) -> Unit,
    onShareOn: (String) -> Unit,
) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.retry()
        onPauseOrDispose { }
    }
    ShareInhalt(
        zustand = zustand,
        onClose = onClose,
        // Only coming back from these retries; returning from the share sheet must not ask the provider again.
        onOpen = { viewModel.leavingToFix(); onOpen(it) },
        onLoadVad = viewModel::loadVad,
        onMode = viewModel::show,
        onCopied = viewModel::used,
        onShareOn = { viewModel.used(); onShareOn(it) },
    )
}

@Composable
fun ShareInhalt(
    zustand: ShareZustand,
    onClose: () -> Unit,
    onOpen: (AppTarget) -> Unit,
    onLoadVad: () -> Unit,
    onMode: (Mode) -> Unit,
    onCopied: () -> Unit,
    onShareOn: (String) -> Unit,
) {
    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.share_title)) }, onUp = onClose) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val wide = Modifier.widthIn(max = 600.dp).fillMaxWidth()
            when (zustand) {
                ShareZustand.Checking -> LinearProgressIndicator(wide)
                ShareZustand.NoAudio -> Message(stringResource(R.string.share_no_audio), wide)
                ShareZustand.NothingHeard -> Message(stringResource(R.string.share_nothing_heard), wide)
                ShareZustand.NeedsSpeechModel -> Message(stringResource(R.string.share_needs_model), wide) {
                    Button(onClick = { onOpen(AppTarget.SETUP) }) { Text(stringResource(R.string.share_open_setup)) }
                }
                is ShareZustand.NeedsVad -> VadCard(zustand, onLoadVad, wide)
                is ShareZustand.Working -> Message(stringResource(progressText(zustand.progress)), wide) {
                    val progress = zustand.progress
                    if (progress == null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
                    }
                }
                is ShareZustand.Failed -> Message(stringResource(failureText(zustand.reason)), wide)
                is ShareZustand.Ready -> Result(zustand, onOpen, onMode, onCopied, onShareOn, wide)
            }
        }
    }
}

@Composable
private fun Message(text: String, modifier: Modifier, extra: @Composable () -> Unit = {}) {
    Card(
        shape = KlartextShapes.Karte,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier,
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            extra()
        }
    }
}

@Composable
private fun VadCard(zustand: ShareZustand.NeedsVad, onLoad: () -> Unit, modifier: Modifier) {
    val size = Formatter.formatShortFileSize(LocalContext.current, zustand.totalBytes)
    Message(stringResource(R.string.share_needs_vad, size), modifier) {
        val status = zustand.status
        when (status) {
            ModelStatus.NotLoaded, is ModelStatus.Failed -> {
                if (status is ModelStatus.Failed) Text(modelStatusText(status), color = MaterialTheme.colorScheme.error)
                Button(onClick = onLoad) { Text(stringResource(R.string.share_load_vad)) }
            }
            is ModelStatus.Downloading -> LinearProgressIndicator(
                progress = { if (status.totalBytes > 0) status.downloadedBytes.toFloat() / status.totalBytes else 0f },
                modifier = Modifier.fillMaxWidth(),
            )
            else -> LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Result(
    zustand: ShareZustand.Ready,
    onOpen: (AppTarget) -> Unit,
    onMode: (Mode) -> Unit,
    onCopied: () -> Unit,
    onShareOn: (String) -> Unit,
    modifier: Modifier,
) {
    // Four segments at about 95 dp each don't hold "Gelassen" at large font sizes, and own modes
    // make more than four; chips wrap instead.
    if (LocalDensity.current.fontScale > 1.3f || zustand.modes.size > 4) {
        FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            zustand.modes.forEach { mode ->
                FilterChip(
                    selected = zustand.mode.id == mode.id,
                    onClick = { onMode(mode) },
                    label = { Text(modeLabel(mode), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.semantics { role = Role.RadioButton },
                )
            }
        }
    } else {
        SingleChoiceSegmentedButtonRow(modifier) {
            zustand.modes.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = zustand.mode == mode,
                    onClick = { onMode(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index, zustand.modes.size),
                    label = { Text(modeLabel(mode), maxLines = 1) },
                )
            }
        }
    }
    if (zustand.mode.needsProvider) {
        Text(
            stringResource(if (zustand.onDevice) R.string.share_device_note else R.string.share_provider_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
    }
    val fallback = zustand.fallback
    if (fallback != null) {
        val hint = fallback.hint()
        Message(stringResource(fallbackText(fallback)), modifier) {
            hint.target?.let { target ->
                TextButton(onClick = { onOpen(target) }) { Text(stringResource(R.string.share_open_provider)) }
            }
        }
    }
    Card(
        shape = KlartextShapes.Karte,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier,
    ) {
        Column(Modifier.padding(24.dp)) {
            val text = zustand.text
            if (text == null) {
                Text(stringResource(R.string.share_rewriting), style = MaterialTheme.typography.bodyLarge)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp))
            } else {
                SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
    val text = zustand.text ?: return
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember(text) { mutableStateOf(false) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
        OutlinedButton(onClick = { onShareOn(text) }) { Text(stringResource(R.string.share_share_on)) }
        Button(onClick = {
            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Klartext", text))) }
            copied = true
            onCopied()
        }) { Text(stringResource(if (copied) R.string.history_copied else R.string.history_copy)) }
    }
}

/** Like the keyboard hints, but nothing is inserted here: the verbatim text is kept. */
internal fun fallbackText(fallback: Fallback): Int = when (fallback) {
    Fallback.NoProvider -> R.string.share_fallback_no_provider
    is Fallback.Provider -> when (fallback.error) {
        ProviderError.NoKey -> R.string.share_fallback_no_key
        ProviderError.InvalidKey -> R.string.share_fallback_invalid_key
        ProviderError.Unauthorized -> R.string.share_fallback_unauthorized
        ProviderError.CleartextNotAllowed -> R.string.share_fallback_cleartext
        ProviderError.RateLimited -> R.string.share_fallback_rate_limited
        ProviderError.Network -> R.string.share_fallback_network
        is ProviderError.Server -> R.string.share_fallback_server
        ProviderError.BadResponse -> R.string.share_fallback_bad_response
        ProviderError.ModelFailed -> R.string.share_fallback_model_failed
        ProviderError.ModelMissing -> R.string.share_fallback_model_missing
    }
}

private fun progressText(progress: TranscriptionProgress?): Int = when (progress?.stage) {
    null, TranscriptionStage.DECODING -> R.string.share_stage_decoding
    TranscriptionStage.DETECTING_SPEECH -> R.string.share_stage_detecting
    TranscriptionStage.TRANSCRIBING -> R.string.share_stage_transcribing
}

private fun failureText(failure: Failure): Int = when (failure) {
    Failure.SPEECH_MODEL_MISSING -> R.string.share_needs_model
    Failure.VAD_MODEL_MISSING -> R.string.share_failed_vad
    Failure.UNREADABLE -> R.string.share_failed_unreadable
    Failure.NO_AUDIO -> R.string.share_no_audio
    Failure.UNSUPPORTED -> R.string.share_failed_unsupported
    Failure.CORRUPT -> R.string.share_failed_corrupt
    Failure.TOO_LONG -> R.string.share_failed_too_long
}

@Preview
@Composable
private fun ShareInhaltPreview() {
    KlartextTheme {
        ShareInhalt(
            ShareZustand.Ready(Mode.SAUBER, "Hallo, ich bin um 9:30 Uhr da.", Fallback.NoProvider),
            {}, {}, {}, {}, {}, {},
        )
    }
}
