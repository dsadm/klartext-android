package de.dsadm.klartext.ui.meetings

import android.Manifest
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.selection.toggleable
import androidx.core.app.ActivityCompat
import android.provider.Settings
import android.net.Uri
import android.content.Intent
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.designsystem.KlartextIcons
import de.dsadm.klartext.designsystem.KlartextShapes
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.stt.meeting.Meeting
import de.dsadm.klartext.stt.meeting.MeetingEnd
import de.dsadm.klartext.stt.meeting.MeetingState
import de.dsadm.klartext.stt.meeting.formatElapsed
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold

@Composable
fun MeetingsScreen(onUp: () -> Unit, onOpen: (String) -> Unit, viewModel: MeetingsViewModel = hiltViewModel()) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var mikrofonFehlt by rememberSaveable { mutableStateOf(false) }
    // Denied for good: Android won't ask again, only the app settings can fix it.
    var mikrofonGesperrt by rememberSaveable { mutableStateOf(false) }
    var benachrichtigungenAus by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        benachrichtigungenAus = !NotificationManagerCompat.from(context).areNotificationsEnabled()
        // Back from the app settings with the microphone allowed: the message has done its job.
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            mikrofonFehlt = false
            mikrofonGesperrt = false
        }
        viewModel.aktualisieren()
        onPauseOrDispose { }
    }

    fun starten() {
        mikrofonFehlt = false
        viewModel.meldungGesehen()
        viewModel.starten()
    }

    // Asked only here, at the first meeting: the microphone if the keyboard setup didn't already,
    // and on Android 13+ the notification. Without the notification the recording still runs.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        benachrichtigungenAus = !NotificationManagerCompat.from(context).areNotificationsEnabled()
        val mic = result[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        if (mic) {
            starten()
        } else {
            mikrofonFehlt = true
            val activity = context as? Activity
            mikrofonGesperrt = activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
        }
    }

    MeetingsInhalt(
        zustand = zustand,
        mikrofonFehlt = mikrofonFehlt,
        benachrichtigungenAus = benachrichtigungenAus,
        onMikrofonEinstellungen = if (mikrofonGesperrt) {
            {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            }
        } else {
            null
        },
        onUp = onUp,
        onStarten = {
            val missing = buildList {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    add(Manifest.permission.RECORD_AUDIO)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (missing.isEmpty()) starten() else launcher.launch(missing.toTypedArray())
        },
        onBeenden = viewModel::beenden,
        onLoeschen = viewModel::loeschen,
        onOeffnen = onOpen,
        onAudioBehalten = viewModel::audioBehalten,
    )
}

@Composable
fun MeetingsInhalt(
    zustand: MeetingsZustand,
    mikrofonFehlt: Boolean,
    benachrichtigungenAus: Boolean,
    onMikrofonEinstellungen: (() -> Unit)?,
    onUp: () -> Unit,
    onStarten: () -> Unit,
    onBeenden: () -> Unit,
    onLoeschen: (String) -> Unit,
    onOeffnen: (String) -> Unit,
    onAudioBehalten: (Boolean) -> Unit,
) {
    var askDelete by rememberSaveable { mutableStateOf<String?>(null) }

    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.meetings_title)) }, onUp = onUp) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "control") {
                AufnahmeKarte(
                    aufnahme = zustand.aufnahme,
                    audioBehalten = zustand.audioBehalten,
                    mikrofonFehlt = mikrofonFehlt,
                    benachrichtigungenAus = benachrichtigungenAus,
                    onMikrofonEinstellungen = onMikrofonEinstellungen,
                    onStarten = onStarten,
                    onBeenden = onBeenden,
                    modifier = Modifier.padding(16.dp),
                )
            }
            item(key = "keep") {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.meetings_keep_audio)) },
                    supportingContent = { Text(stringResource(R.string.meetings_keep_audio_summary)) },
                    trailingContent = { Switch(checked = zustand.audioBehalten, onCheckedChange = null) },
                    // toggleable, not clickable: TalkBack then says whether it is on or off.
                    modifier = Modifier.toggleable(value = zustand.audioBehalten, role = Role.Switch, onValueChange = onAudioBehalten),
                )
            }
            item(key = "header") {
                Text(
                    stringResource(R.string.meetings_recordings),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (!zustand.laedt && zustand.meetings.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.meetings_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }
            items(zustand.meetings, key = { it.id }) { meeting ->
                MeetingRow(meeting, onOpen = { onOeffnen(meeting.id) }, onDelete = { askDelete = meeting.id })
            }
        }
    }

    askDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { askDelete = null },
            title = { Text(stringResource(R.string.meetings_delete_title)) },
            text = { Text(stringResource(R.string.meetings_delete_text)) },
            confirmButton = {
                TextButton(onClick = { askDelete = null; onLoeschen(id) }) { Text(stringResource(R.string.meetings_delete_confirm)) }
            },
            dismissButton = { TextButton(onClick = { askDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun AufnahmeKarte(
    aufnahme: MeetingState,
    audioBehalten: Boolean,
    mikrofonFehlt: Boolean,
    benachrichtigungenAus: Boolean,
    onMikrofonEinstellungen: (() -> Unit)?,
    onStarten: () -> Unit,
    onBeenden: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val laeuft = aufnahme !is MeetingState.Idle
    Card(
        shape = KlartextShapes.Karte,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier.widthIn(max = 600.dp).fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = when (aufnahme) {
                    is MeetingState.Recording -> formatElapsed(aufnahme.elapsedMillis)
                    else -> formatElapsed(0)
                },
                style = MaterialTheme.typography.displayMedium,
                color = if (laeuft) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val label = stringResource(if (laeuft) R.string.meetings_stop else R.string.meetings_start)
            FilledIconButton(
                onClick = if (laeuft) onBeenden else onStarten,
                enabled = aufnahme !is MeetingState.Starting,
                modifier = Modifier.size(96.dp),
                colors = if (laeuft) {
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    )
                } else {
                    IconButtonDefaults.filledIconButtonColors()
                },
            ) {
                Icon(
                    if (laeuft) KlartextIcons.Stopp else KlartextIcons.Mikrofon,
                    contentDescription = label,
                    modifier = Modifier.size(40.dp),
                )
            }
            Text(
                text = if (aufnahme is MeetingState.Starting) stringResource(R.string.meetings_starting) else label,
                style = MaterialTheme.typography.titleMedium,
            )
            val meldung = when {
                mikrofonFehlt -> stringResource(R.string.meetings_need_mic)
                aufnahme is MeetingState.Recording && aufnahme.silenced -> stringResource(R.string.meetings_silenced)
                aufnahme is MeetingState.Idle -> endText(aufnahme.ended)
                else -> null
            }
            if (meldung != null) {
                Text(
                    meldung,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (mikrofonFehlt && onMikrofonEinstellungen != null) {
                OutlinedButton(onClick = onMikrofonEinstellungen) { Text(stringResource(R.string.setup_mic_settings)) }
            }
            Text(
                stringResource(if (audioBehalten) R.string.meetings_privacy_keep else R.string.meetings_privacy) + if (laeuft) " " + stringResource(R.string.meetings_limit) else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (benachrichtigungenAus) {
                Text(
                    stringResource(R.string.meetings_no_notifications),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun endText(ended: MeetingEnd?): String? = when (ended) {
    null, MeetingEnd.USER -> null
    MeetingEnd.LIMIT -> stringResource(R.string.meetings_end_limit)
    MeetingEnd.STORAGE_FULL -> stringResource(R.string.meetings_end_storage)
    MeetingEnd.MIC_BUSY -> stringResource(R.string.meetings_end_busy)
    MeetingEnd.MIC_LOST -> stringResource(R.string.meetings_end_lost)
    MeetingEnd.FAILED -> stringResource(R.string.meetings_end_failed)
}

@Composable
private fun MeetingRow(meeting: Meeting, onOpen: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val date = DateUtils.formatDateTime(
        context,
        meeting.startedAt,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL,
    )
    ListItem(
        headlineContent = { Text(date) },
        supportingContent = {
            val status = stringResource(if (meeting.hasTranscript) R.string.meetings_row_done else R.string.meetings_row_open)
            Text("${formatElapsed(meeting.durationMillis)} · $status")
        },
        trailingContent = {
            IconButton(onClick = onDelete) {
                Icon(KlartextIcons.Entfernen, contentDescription = stringResource(R.string.meetings_delete))
            }
        },
        modifier = Modifier.clickable(onClickLabel = stringResource(R.string.meetings_open), onClick = onOpen),
    )
}

@Preview
@Composable
private fun MeetingsVorschau() {
    KlartextTheme {
        MeetingsInhalt(
            zustand = MeetingsZustand(
                aufnahme = MeetingState.Recording("a", 0, 754_000),
                laedt = false,
                meetings = listOf(Meeting("b", 1_765_000_000_000, 2_712_000, 16_000)),
            ),
            mikrofonFehlt = false,
            benachrichtigungenAus = true,
            onMikrofonEinstellungen = null,
            onUp = {},
            onStarten = {},
            onBeenden = {},
            onLoeschen = {},
            onOeffnen = {},
            onAudioBehalten = {},
        )
    }
}
