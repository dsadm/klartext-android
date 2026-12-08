package de.dsadm.klartext.ui.labor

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.designsystem.KlartextShapes
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.llm.labor.LaborReport
import de.dsadm.klartext.llm.labor.LaborRun
import de.dsadm.klartext.llm.labor.LaborSession
import de.dsadm.klartext.llm.model.LlmModel
import de.dsadm.klartext.llm.model.LlmModelStatus
import de.dsadm.klartext.llm.model.LlmModels
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold
import de.dsadm.klartext.ui.common.modeLabel
import kotlinx.coroutines.launch

@Composable
fun LaborScreen(onUp: () -> Unit, viewModel: LaborViewModel = hiltViewModel()) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.follow()
        onPauseOrDispose { }
    }
    LaborInhalt(
        zustand = zustand,
        onLaden = viewModel::laden,
        onLoeschen = viewModel::loeschen,
        onStarten = viewModel::starten,
        onAbbrechen = viewModel::abbrechen,
        onUp = onUp,
    )
}

@Composable
fun LaborInhalt(
    zustand: LaborZustand,
    onLaden: (LlmModel) -> Unit,
    onLoeschen: (LlmModel) -> Unit,
    onStarten: (LlmModel) -> Unit,
    onAbbrechen: () -> Unit,
    onUp: () -> Unit,
) {
    var askConsent by rememberSaveable { mutableStateOf<String?>(null) }
    var askDelete by rememberSaveable { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun size(model: LlmModel) = Formatter.formatShortFileSize(context, model.sizeBytes)

    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.labor_title)) }, onUp = onUp) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.labor_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(max = 600.dp),
            )
            for (modell in zustand.modelle) {
                ModellKarte(
                    modell = modell,
                    size = size(modell.model),
                    lauf = zustand.lauf,
                    onLaden = { askConsent = modell.model.id },
                    onLoeschen = { askDelete = modell.model.id },
                    onStarten = { onStarten(modell.model) },
                )
            }
            val lauf = zustand.lauf
            if (lauf != null) {
                Column(Modifier.widthIn(max = 600.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (lauf.geladen) {
                            stringResource(R.string.labor_running, lauf.model.name, lauf.fertig, lauf.gesamt)
                        } else {
                            stringResource(R.string.labor_running_load, lauf.model.name)
                        },
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    if (lauf.geladen) {
                        LinearProgressIndicator(progress = { lauf.fertig.toFloat() / lauf.gesamt }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    OutlinedButton(onClick = onAbbrechen) { Text(stringResource(R.string.labor_stop)) }
                }
            }
            zustand.fehler?.let { fehler ->
                Text(
                    stringResource(if (fehler == LaborFehler.LADEN) R.string.labor_error_load else R.string.labor_error_cancelled),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (zustand.bericht.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Klartext Labor", zustand.bericht)))
                            copied = true
                        }
                    }) { Text(stringResource(R.string.labor_copy)) }
                    if (copied) Text(stringResource(R.string.labor_copied), modifier = Modifier.padding(top = 10.dp))
                }
            }
            for (sitzung in zustand.sitzungen.asReversed()) {
                SitzungsErgebnis(sitzung)
            }
        }
    }

    zustand.modelle.firstOrNull { it.model.id == askConsent }?.let { modell ->
        AlertDialog(
            onDismissRequest = { askConsent = null },
            title = { Text(stringResource(R.string.labor_consent_title, modell.model.name)) },
            text = { Text(stringResource(R.string.labor_consent_text, size(modell.model))) },
            confirmButton = {
                TextButton(onClick = { askConsent = null; onLaden(modell.model) }) { Text(stringResource(R.string.labor_load)) }
            },
            dismissButton = { TextButton(onClick = { askConsent = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    zustand.modelle.firstOrNull { it.model.id == askDelete }?.let { modell ->
        AlertDialog(
            onDismissRequest = { askDelete = null },
            title = { Text(stringResource(R.string.labor_delete_title, modell.model.name)) },
            text = { Text(stringResource(R.string.labor_delete_text)) },
            confirmButton = {
                TextButton(onClick = { askDelete = null; onLoeschen(modell.model) }) { Text(stringResource(R.string.model_delete)) }
            },
            dismissButton = { TextButton(onClick = { askDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ModellKarte(
    modell: LaborModell,
    size: String,
    lauf: LaborLauf?,
    onLaden: () -> Unit,
    onLoeschen: () -> Unit,
    onStarten: () -> Unit,
) {
    val status = modell.status
    Card(
        shape = KlartextShapes.Karte,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${modell.model.name} · $size", style = MaterialTheme.typography.titleMedium)
            Text(statusText(status), style = MaterialTheme.typography.bodyMedium)
            when (status) {
                is LlmModelStatus.Downloading -> LinearProgressIndicator(
                    progress = { if (status.totalBytes > 0) status.downloadedBytes.toFloat() / status.totalBytes else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
                LlmModelStatus.Verifying, LlmModelStatus.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> Unit
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                when (status) {
                    LlmModelStatus.NotLoaded, is LlmModelStatus.Failed -> Button(onClick = onLaden) {
                        Text(stringResource(if (status is LlmModelStatus.Failed) R.string.model_retry else R.string.labor_load))
                    }
                    LlmModelStatus.Ready -> {
                        Button(onClick = onStarten, enabled = lauf == null) { Text(stringResource(R.string.labor_start)) }
                        OutlinedButton(onClick = onLoeschen, enabled = lauf == null) { Text(stringResource(R.string.model_delete)) }
                    }
                    is LlmModelStatus.Downloading -> OutlinedButton(onClick = onLoeschen) {
                        Text(stringResource(R.string.model_cancel))
                    }
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun statusText(status: LlmModelStatus): String {
    val context = LocalContext.current
    return when (status) {
        LlmModelStatus.Checking -> stringResource(R.string.model_status_checking)
        LlmModelStatus.NotLoaded -> stringResource(R.string.model_status_not_loaded)
        is LlmModelStatus.Downloading -> stringResource(
            R.string.model_status_downloading,
            Formatter.formatShortFileSize(context, status.downloadedBytes),
            Formatter.formatShortFileSize(context, status.totalBytes),
        )
        LlmModelStatus.Verifying -> stringResource(R.string.model_status_verifying)
        LlmModelStatus.Ready -> stringResource(R.string.model_status_ready)
        is LlmModelStatus.Failed -> stringResource(
            when (status.reason) {
                LlmModelStatus.Reason.NO_STORAGE -> R.string.model_error_no_storage
                LlmModelStatus.Reason.NOT_ENOUGH_SPACE -> R.string.model_error_space
                LlmModelStatus.Reason.NETWORK -> R.string.model_error_network
                LlmModelStatus.Reason.CORRUPT -> R.string.model_error_corrupt
            },
        )
    }
}

@Composable
private fun SitzungsErgebnis(sitzung: LaborSession) {
    Column(Modifier.widthIn(max = 600.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider()
        Text(
            stringResource(
                R.string.labor_session,
                sitzung.modelName,
                LaborReport.seconds(sitzung.loadMillis),
                LaborReport.megabytes(sitzung.pssAfterLoadBytes),
                sitzung.backend.removePrefix("lib").removeSuffix(".so"),
            ),
            style = MaterialTheme.typography.titleSmall,
        )
        for (run in sitzung.runs) LaufErgebnis(run)
    }
}

@Composable
private fun LaufErgebnis(run: LaborRun) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${run.sample.title} · ${modeLabel(run.mode)}", style = MaterialTheme.typography.labelLarge)
        Text(
            LaborReport.metrics(run),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val output = run.output
        val completion = run.completion
        SelectionContainer {
            when {
                output != null -> Text(output, style = MaterialTheme.typography.bodyMedium)
                completion != null -> Column {
                    Text(stringResource(R.string.labor_rejected), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Text(completion.text.trim(), style = MaterialTheme.typography.bodyMedium)
                }
                else -> Text(stringResource(R.string.labor_failed), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Preview
@Composable
private fun LaborInhaltPreview() {
    KlartextTheme {
        LaborInhalt(
            zustand = LaborZustand(
                modelle = listOf(
                    LaborModell(LlmModels.gemma3_1b, LlmModelStatus.Ready),
                    LaborModell(LlmModels.gemma3_4b, LlmModelStatus.Downloading(900_000_000, LlmModels.gemma3_4b.sizeBytes)),
                ),
                lauf = LaborLauf(LlmModels.gemma3_1b, geladen = true, fertig = 4, gesamt = 9),
            ),
            onLaden = {}, onLoeschen = {}, onStarten = {}, onAbbrechen = {}, onUp = {},
        )
    }
}
