package de.dsadm.klartext.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import android.content.ClipData
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.designsystem.Wordmark
import de.dsadm.klartext.stt.meeting.MeetingRecording
import de.dsadm.klartext.stt.meeting.MeetingState
import de.dsadm.klartext.stt.meeting.formatElapsed
import de.dsadm.klartext.ui.common.modeLabel
import de.dsadm.klartext.ui.common.modelStatusText
import de.dsadm.klartext.ui.provider.kindLabel

/** Destinations reachable from the overview. */
enum class HomeZiel { KEPT_DICTATIONS, SETUP, MODEL, OWN_MODES, APP_MODES, PROVIDER, DICTIONARY, HISTORY, MEETINGS, PRIVACY, CRASH, LABOR }

/** One row on the overview: title plus its current value. */
data class HomeRow(val ziel: HomeZiel, val title: String, val summary: String)

@Composable
fun HomeScreen(onOpen: (HomeZiel) -> Unit, viewModel: HomeViewModel = hiltViewModel()) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    var showCrash by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        viewModel.aktualisieren()
        onPauseOrDispose { }
    }
    val meeting by MeetingRecording.state.collectAsStateWithLifecycle()
    val dictionary = zustand.settings?.dictionary
    val rows = listOfNotNull(
        // First, because these recordings are gone after a day.
        zustand.aufbewahrt.takeIf { it > 0 }?.let {
            HomeRow(HomeZiel.KEPT_DICTATIONS, stringResource(R.string.kept_title), pluralStringResource(R.plurals.kept_summary, it, it))
        },
        HomeRow(
            HomeZiel.SETUP,
            stringResource(R.string.setup_title),
            when (val open = zustand.offeneSchritte) {
                null -> ""
                0 -> stringResource(R.string.setup_done)
                else -> pluralStringResource(R.plurals.setup_open, open, open)
            },
        ),
        HomeRow(HomeZiel.MODEL, stringResource(R.string.model_title), modelStatusText(zustand.modelStatus)),
        HomeRow(
            HomeZiel.OWN_MODES,
            stringResource(R.string.modes_title),
            zustand.settings?.customModes?.let { own ->
                if (own.isEmpty()) stringResource(R.string.modes_summary_none) else own.joinToString(", ") { it.name }
            }.orEmpty(),
        ),
        HomeRow(
            HomeZiel.APP_MODES,
            stringResource(R.string.appmodes_title),
            zustand.settings?.let { s ->
                stringResource(R.string.appmodes_summary, modeLabel(s.defaultMode), pluralStringResource(R.plurals.apps, s.appModes.size, s.appModes.size))
            }.orEmpty(),
        ),
        HomeRow(
            HomeZiel.PROVIDER,
            stringResource(R.string.provider_title),
            providerSummary(zustand),
        ),
        HomeRow(
            HomeZiel.DICTIONARY,
            stringResource(R.string.dictionary_title),
            if (dictionary == null) "" else stringResource(
                R.string.dictionary_summary,
                pluralStringResource(R.plurals.terms, dictionary.terms.size, dictionary.terms.size),
                pluralStringResource(R.plurals.replacements, dictionary.replacements.size, dictionary.replacements.size),
            ),
        ),
        HomeRow(
            HomeZiel.HISTORY,
            stringResource(R.string.history_title),
            zustand.settings?.let { stringResource(if (it.historyEnabled) R.string.history_on else R.string.history_off) }.orEmpty(),
        ),
        HomeRow(
            HomeZiel.MEETINGS,
            stringResource(R.string.meetings_title),
            when (val m = meeting) {
                is MeetingState.Recording -> stringResource(R.string.meetings_summary_recording, formatElapsed(m.elapsedMillis))
                MeetingState.Starting -> stringResource(R.string.meetings_starting)
                is MeetingState.Idle -> stringResource(R.string.meetings_summary)
            },
        ),
        HomeRow(HomeZiel.PRIVACY, stringResource(R.string.privacy_title), stringResource(R.string.privacy_summary)),
    ) + listOfNotNull(
        zustand.absturz?.let { HomeRow(HomeZiel.CRASH, stringResource(R.string.crash_title), stringResource(R.string.crash_summary)) },
    )
    HomeInhalt(rows, onOpen = { ziel -> if (ziel == HomeZiel.CRASH) showCrash = true else onOpen(ziel) })
    val report = zustand.absturz
    if (showCrash && report != null) {
        CrashDialog(report, onDelete = { viewModel.absturzLoeschen(); showCrash = false }, onDismiss = { showCrash = false })
    }
}

@Composable
private fun CrashDialog(report: String, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.crash_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.crash_text), style = MaterialTheme.typography.bodyMedium)
                SelectionContainer {
                    Text(report, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 12.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Klartext", report))) } }) { Text(stringResource(R.string.crash_copy)) }
        },
        dismissButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.crash_delete)) } },
    )
}

@Composable
fun HomeInhalt(rows: List<HomeRow>, onOpen: (HomeZiel) -> Unit, modifier: Modifier = Modifier) {
    // Five taps on the wordmark open the hidden lab; no ripple, nothing announced.
    var taps by rememberSaveable { mutableIntStateOf(0) }
    LazyColumn(modifier = modifier.fillMaxSize(), contentPadding = WindowInsets.safeDrawing.asPaddingValues()) {
        item(key = "header") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 24.dp)) {
                Wordmark(
                    Modifier.clickable(interactionSource = null, indication = null) {
                        taps += 1
                        if (taps >= LABOR_TAPS) {
                            taps = 0
                            onOpen(HomeZiel.LABOR)
                        }
                    },
                )
                Text(
                    stringResource(R.string.claim),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        items(rows, key = { it.ziel }) { row ->
            ListItem(
                headlineContent = { Text(row.title) },
                supportingContent = { Text(row.summary, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.clickable(role = Role.Button) { onOpen(row.ziel) },
            )
        }
    }
}

private const val LABOR_TAPS = 5

/** "Auf dem Gerät (Gemma)" already names the model; instead it says when the model is missing. */
@Composable
private fun providerSummary(zustand: HomeZustand): String {
    val settings = zustand.settings ?: return ""
    val provider = settings.provider ?: return stringResource(R.string.provider_none)
    if (provider.kind != ProviderKind.ON_DEVICE) return kindLabel(provider.kind) + " · " + provider.model
    if (zustand.geraetModellBereit) return kindLabel(provider.kind)
    return kindLabel(provider.kind) + " · " + stringResource(R.string.provider_device_model_missing)
}
