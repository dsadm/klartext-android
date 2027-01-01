package de.dsadm.klartext.ui.meetings

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.designsystem.KlartextShapes
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.stt.meeting.Meeting
import de.dsadm.klartext.stt.meeting.MeetingStage
import de.dsadm.klartext.stt.meeting.MeetingTranscript
import de.dsadm.klartext.stt.meeting.MeetingTranscription.Failure
import de.dsadm.klartext.stt.meeting.SpeakerTurn
import de.dsadm.klartext.stt.meeting.formatElapsed
import de.dsadm.klartext.stt.model.ModelStatus
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold
import de.dsadm.klartext.ui.common.modelStatusText
import kotlinx.coroutines.launch

/** Choices for the number of speakers; null is "automatic". */
private val SPRECHER_WAHL = listOf(null, 2, 3, 4, 5, 6)

@Composable
fun MeetingScreen(
    id: String,
    onUp: () -> Unit,
    onModel: () -> Unit,
    onProvider: () -> Unit,
    viewModel: MeetingViewModel = hiltViewModel(),
) {
    LaunchedEffect(id) { viewModel.open(id) }
    val seite by viewModel.seite.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.zurueck()
        onPauseOrDispose { }
    }
    val context = LocalContext.current
    MeetingInhalt(
        seite = seite,
        onUp = onUp,
        onModel = onModel,
        onSprecher = viewModel::sprecherWaehlen,
        onAbschreiben = viewModel::abschreiben,
        onModelleLaden = viewModel::modelleLaden,
        onAbbrechen = viewModel::abbrechen,
        onUmbenennen = viewModel::umbenennen,
        onMeldungGesehen = viewModel::meldungGesehen,
        onTeilen = { text -> shareText(context, text) },
        zusammenfassung = ZusammenfassungAktionen(
            onSchreiben = { viewModel.zusammenfassen(speakerLabels(context, seite)) },
            onZustimmen = { viewModel.zustimmen(speakerLabels(context, seite)) },
            onAblehnen = viewModel::ablehnen,
            onAbbrechen = viewModel::zusammenfassungAbbrechen,
            onAnbieter = onProvider,
        ),
    )
}

/** "Sprecher 1", "Sprecher 2", … for everyone in the Abschrift; two at least, as examples for the Anbieter. */
private fun speakerLabels(context: Context, seite: MeetingSeite): List<String> {
    val count = (seite.zustand as? MeetingZustand.Abschrift)?.transcript?.speakerCount ?: 0
    return List(maxOf(count, 2)) { context.getString(R.string.meeting_speaker, it + 1) }
}

private fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null))
}

@Composable
fun MeetingInhalt(
    seite: MeetingSeite,
    onUp: () -> Unit,
    onModel: () -> Unit,
    onSprecher: (Int?) -> Unit,
    onAbschreiben: () -> Unit,
    onModelleLaden: () -> Unit,
    onAbbrechen: () -> Unit,
    onUmbenennen: (Int, String) -> Unit,
    onMeldungGesehen: () -> Unit,
    onTeilen: (String) -> Unit,
    zusammenfassung: ZusammenfassungAktionen,
) {
    val zustand = seite.zustand
    val fasstZusammen = seite.zusammenfassung.laeuft
    val snackbar = remember { SnackbarHostState() }
    val nameFehler = stringResource(R.string.meeting_rename_failed)
    LaunchedEffect(seite.nameNichtGespeichert) {
        if (seite.nameNichtGespeichert) {
            onMeldungGesehen()
            snackbar.showSnackbar(nameFehler)
        }
    }
    // Transcribing or summarizing a long meeting takes a while; the screen must not go off meanwhile, because
    // without a foreground service Android throttles (or stops) the work in the background.
    if (zustand is MeetingZustand.Arbeitet || fasstZusammen) KeepScreenOn()
    var umbenennen by rememberSaveable { mutableStateOf<Int?>(null) }
    // Leaving cancels the work; a stray back swipe must not throw away an hour of work.
    // Saving can't be cancelled anyway, so then there is nothing to ask.
    val fragtVorAbbruch = zustand is MeetingZustand.Arbeitet && !zustand.speichert || fasstZusammen
    var askLeave by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = fragtVorAbbruch) { askLeave = true }
    val up = { if (fragtVorAbbruch) askLeave = true else onUp() }

    if (askLeave && fragtVorAbbruch) {
        AlertDialog(
            onDismissRequest = { askLeave = false },
            title = { Text(stringResource(if (fasstZusammen) R.string.summary_leave_title else R.string.meeting_leave_title)) },
            text = { Text(stringResource(if (fasstZusammen) R.string.summary_leave_text else R.string.meeting_leave_text)) },
            confirmButton = { TextButton(onClick = { askLeave = false; onUp() }) { Text(stringResource(R.string.meeting_leave_confirm)) } },
            dismissButton = { TextButton(onClick = { askLeave = false }) { Text(stringResource(if (fasstZusammen) R.string.summary_leave_stay else R.string.meeting_leave_stay)) } },
        )
    }

    seite.zusammenfassung.frage?.let { config ->
        ZustimmungDialog(config, onJa = zusammenfassung.onZustimmen, onNein = zusammenfassung.onAblehnen)
    }

    SettingsScaffold(
        title = { ScreenTitle(stringResource(R.string.meeting_title)) },
        onUp = up,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val wide = Modifier.widthIn(max = 600.dp).fillMaxWidth()
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            seite.meeting?.let { meeting -> item(key = "kopf") { Kopf(meeting, wide) } }
            when (zustand) {
                MeetingZustand.Laedt -> item { LinearProgressIndicator(wide) }
                MeetingZustand.Weg -> item { Nachricht(stringResource(R.string.meeting_gone), wide) }
                MeetingZustand.Unlesbar -> item { Nachricht(stringResource(R.string.meeting_unreadable), wide) }
                MeetingZustand.Bereit -> item { StartKarte(seite.sprecher, onSprecher, onAbschreiben, wide) }
                MeetingZustand.BrauchtSprachmodell -> item {
                    Nachricht(stringResource(R.string.meeting_needs_model), wide) {
                        Button(onClick = onModel) { Text(stringResource(R.string.meeting_open_model)) }
                    }
                }
                is MeetingZustand.BrauchtSprechermodelle -> item { ModellKarte(zustand, onModelleLaden, wide) }
                is MeetingZustand.Arbeitet -> item { Fortschritt(zustand, onAbbrechen, wide) }
                is MeetingZustand.Fehler -> item {
                    Nachricht(stringResource(fehlerText(zustand.grund)), wide) {
                        if (zustand.grund != Failure.AUDIO_MISSING && seite.meeting?.hasAudio == true) {
                            OutlinedButton(onClick = onAbschreiben) { Text(stringResource(R.string.meeting_retry)) }
                        }
                    }
                }
                is MeetingZustand.Abschrift -> {
                    item(key = "zusammenfassung") {
                        ZusammenfassungKarte(seite.zusammenfassung, zustand.transcript.names, zusammenfassung, onTeilen, wide)
                    }
                    item(key = "aktionen") { Aktionen(zustand.transcript, seite.meeting?.hasAudio == true, onTeilen, wide) }
                    items(zustand.transcript.turns) { turn ->
                        Beitrag(turn, zustand.transcript, onName = { umbenennen = turn.speaker }, modifier = wide)
                    }
                }
            }
        }
    }

    val abschrift = zustand as? MeetingZustand.Abschrift
    val sprecher = umbenennen
    if (abschrift != null && sprecher != null) {
        UmbenennenDialog(
            aktuell = abschrift.transcript.names[sprecher].orEmpty(),
            standard = stringResource(R.string.meeting_speaker, sprecher + 1),
            onDismiss = { umbenennen = null },
            onSave = { name ->
                umbenennen = null
                onUmbenennen(sprecher, name)
            },
        )
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun Kopf(meeting: Meeting, modifier: Modifier) {
    val context = LocalContext.current
    val date = DateUtils.formatDateTime(
        context,
        meeting.startedAt,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL,
    )
    Text(
        "$date · ${formatElapsed(meeting.durationMillis)}",
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier,
    )
}

@Composable
internal fun Nachricht(text: String, modifier: Modifier, extra: @Composable () -> Unit = {}) {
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
private fun StartKarte(sprecher: Int?, onSprecher: (Int?) -> Unit, onAbschreiben: () -> Unit, modifier: Modifier) {
    Nachricht(stringResource(R.string.meeting_intro), modifier) {
        Text(stringResource(R.string.meeting_speakers), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SPRECHER_WAHL.forEach { anzahl ->
                FilterChip(
                    selected = sprecher == anzahl,
                    onClick = { onSprecher(anzahl) },
                    label = { Text(anzahl?.toString() ?: stringResource(R.string.meeting_speakers_auto)) },
                )
            }
        }
        Button(onClick = onAbschreiben) { Text(stringResource(R.string.meeting_start)) }
    }
}

@Composable
private fun ModellKarte(zustand: MeetingZustand.BrauchtSprechermodelle, onLoad: () -> Unit, modifier: Modifier) {
    val size = Formatter.formatShortFileSize(LocalContext.current, zustand.totalBytes)
    Nachricht(stringResource(R.string.meeting_needs_speaker_models, size), modifier) {
        val status = zustand.status
        when (status) {
            ModelStatus.NotLoaded, is ModelStatus.Failed -> {
                if (status is ModelStatus.Failed) Text(modelStatusText(status), color = MaterialTheme.colorScheme.error)
                Button(onClick = onLoad) { Text(stringResource(R.string.meeting_load_models)) }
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
private fun Fortschritt(zustand: MeetingZustand.Arbeitet, onAbbrechen: () -> Unit, modifier: Modifier) {
    val progress = zustand.progress
    val text = when {
        zustand.speichert -> R.string.meeting_stage_saving
        progress == null -> R.string.meeting_stage_preparing
        progress.stage == MeetingStage.SPEAKERS -> R.string.meeting_stage_speakers
        else -> R.string.meeting_stage_transcribing
    }
    Nachricht(stringResource(text), modifier) {
        if (progress == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
        }
        Text(
            stringResource(R.string.meeting_keep_open),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!zustand.speichert) OutlinedButton(onClick = onAbbrechen) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
private fun Aktionen(transcript: MeetingTranscript, audioDa: Boolean, onTeilen: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember(transcript) { mutableStateOf(false) }
    fun text() = transcript.plainText { context.getString(R.string.meeting_speaker, it + 1) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(if (audioDa) R.string.meeting_audio_kept else R.string.meeting_audio_deleted),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.meeting_rename_tip),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            OutlinedButton(onClick = { onTeilen(text()) }) { Text(stringResource(R.string.meeting_share)) }
            Button(onClick = {
                val plain = text()
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Klartext", plain))) }
                copied = true
            }) { Text(stringResource(if (copied) R.string.meeting_copied else R.string.meeting_copy)) }
        }
    }
}

@Composable
private fun Beitrag(turn: SpeakerTurn, transcript: MeetingTranscript, onName: () -> Unit, modifier: Modifier) {
    val standard = stringResource(R.string.meeting_speaker, turn.speaker + 1)
    val name = transcript.nameOf(turn.speaker) { standard }
    val action = stringResource(R.string.meeting_rename_action, name)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            // At least 48 dp high, so the name is easy to hit.
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clickable(onClickLabel = action, role = Role.Button, onClick = onName),
        )
        SelectionContainer { Text(turn.text, style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun UmbenennenDialog(aktuell: String, standard: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(aktuell) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.meeting_rename_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.meeting_rename_label)) },
                    placeholder = { Text(standard) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                Text(stringResource(R.string.meeting_rename_hint, standard), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name) }) { Text(stringResource(R.string.meeting_rename_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun fehlerText(grund: Failure?): Int = when (grund) {
    Failure.CORRUPT -> R.string.meeting_failed_corrupt
    Failure.NO_SPEECH -> R.string.meeting_failed_no_speech
    Failure.AUDIO_MISSING -> R.string.meeting_failed_audio_missing
    Failure.SPEECH_MODEL_MISSING -> R.string.meeting_needs_model
    Failure.SPEAKER_MODELS_MISSING -> R.string.meeting_failed_models
    null -> R.string.meeting_failed
}

@Preview
@Composable
private fun MeetingVorschau() {
    KlartextTheme {
        MeetingInhalt(
            seite = MeetingSeite(
                meeting = Meeting("a", 1_765_000_000_000, 2_712_000, 16_000, hasAudio = false, hasTranscript = true),
                zustand = MeetingZustand.Abschrift(
                    MeetingTranscript(
                        turns = listOf(SpeakerTurn(0, "Dann fangen wir an."), SpeakerTurn(1, "Ich habe die Zahlen dabei.")),
                        createdAt = 0,
                        names = mapOf(0 to "Anna"),
                    ),
                ),
            ),
            onUp = {}, onModel = {}, onSprecher = {}, onAbschreiben = {}, onModelleLaden = {}, onAbbrechen = {}, onMeldungGesehen = {},
            onUmbenennen = { _, _ -> }, onTeilen = {}, zusammenfassung = ZusammenfassungAktionen(),
        )
    }
}
