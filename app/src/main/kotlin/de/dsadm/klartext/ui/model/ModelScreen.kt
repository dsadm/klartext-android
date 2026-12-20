package de.dsadm.klartext.ui.model

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.llm.model.LlmModels
import de.dsadm.klartext.designsystem.KlartextShapes
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold
import de.dsadm.klartext.ui.common.modelStatusText

@Composable
fun ModelScreen(onUp: () -> Unit, viewModel: ModelViewModel = hiltViewModel()) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.follow()
        onPauseOrDispose { }
    }
    ModelInhalt(
        zustand = zustand,
        onLaden = viewModel::laden,
        onLoeschen = viewModel::loeschen,
        onSprachmodellLoeschen = viewModel::sprachmodellLoeschen,
        onUp = onUp,
    )
}

@Composable
fun ModelInhalt(
    zustand: ModelZustand,
    onLaden: () -> Unit,
    onLoeschen: () -> Unit,
    onSprachmodellLoeschen: () -> Unit,
    onUp: () -> Unit,
) {
    var askConsent by rememberSaveable { mutableStateOf(false) }
    var askDelete by rememberSaveable { mutableStateOf(false) }
    var askDeleteLanguage by rememberSaveable { mutableStateOf(false) }
    val status = zustand.status
    val size = Formatter.formatShortFileSize(LocalContext.current, zustand.totalBytes)

    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.model_title)) }, onUp = onUp) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Card(
                shape = KlartextShapes.Karte,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.model_name), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = modelStatusText(status),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    when (status) {
                        is ModelStatus.Downloading -> LinearProgressIndicator(
                            progress = { if (status.totalBytes > 0) status.downloadedBytes.toFloat() / status.totalBytes else 0f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        ModelStatus.Verifying, ModelStatus.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        else -> Unit
                    }
                    when (status) {
                        ModelStatus.NotLoaded, is ModelStatus.Failed -> Button(onClick = { askConsent = true }) {
                            Text(stringResource(if (status is ModelStatus.Failed) R.string.model_retry else R.string.model_load))
                        }
                        ModelStatus.Ready -> OutlinedButton(onClick = { askDelete = true }) {
                            Text(stringResource(R.string.model_delete))
                        }
                        is ModelStatus.Downloading -> OutlinedButton(onClick = onLoeschen) {
                            Text(stringResource(R.string.model_cancel))
                        }
                        else -> Unit
                    }
                }
            }
            if (zustand.sprachmodellDa) {
                Card(
                    shape = KlartextShapes.Karte,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
                ) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(LlmModels.gemma3_4b.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(
                                R.string.model_language_text,
                                Formatter.formatShortFileSize(LocalContext.current, LlmModels.gemma3_4b.sizeBytes),
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        OutlinedButton(onClick = { askDeleteLanguage = true }) { Text(stringResource(R.string.model_delete)) }
                    }
                }
            }
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth()) {
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.model_footer, size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }

    if (askConsent) {
        AlertDialog(
            onDismissRequest = { askConsent = false },
            title = { Text(stringResource(R.string.model_consent_title)) },
            text = { Text(stringResource(R.string.model_consent_text, size)) },
            confirmButton = {
                TextButton(onClick = { askConsent = false; onLaden() }) { Text(stringResource(R.string.model_consent_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { askConsent = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    if (askDeleteLanguage) {
        AlertDialog(
            onDismissRequest = { askDeleteLanguage = false },
            title = { Text(stringResource(R.string.labor_delete_title, LlmModels.gemma3_4b.name)) },
            text = { Text(stringResource(R.string.labor_delete_text)) },
            confirmButton = {
                TextButton(onClick = { askDeleteLanguage = false; onSprachmodellLoeschen() }) { Text(stringResource(R.string.model_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { askDeleteLanguage = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text(stringResource(R.string.model_delete_title)) },
            text = { Text(stringResource(R.string.model_delete_text)) },
            confirmButton = {
                TextButton(onClick = { askDelete = false; onLoeschen() }) { Text(stringResource(R.string.model_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { askDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Preview
@Composable
private fun ModelInhaltPreview() {
    KlartextTheme {
        ModelInhalt(ModelZustand(ModelStatus.Downloading(312_000_000, 670_576_784), 670_576_784, sprachmodellDa = true), {}, {}, {}, {})
    }
}
