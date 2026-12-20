package de.dsadm.klartext.ui.history

import android.content.ClipData
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.core.history.HistoryEntry
import de.dsadm.klartext.designsystem.KlartextIcons
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold
import de.dsadm.klartext.ui.common.modeLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun HistoryScreen(onUp: () -> Unit, viewModel: HistoryViewModel = hiltViewModel()) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    HistoryInhalt(
        zustand = zustand,
        onUp = onUp,
        onEinschalten = viewModel::einschalten,
        onLoeschen = viewModel::loeschen,
        onWiederherstellen = viewModel::wiederherstellen,
        onAllesLoeschen = viewModel::allesLoeschen,
    )
}

@Composable
fun HistoryInhalt(
    zustand: HistoryZustand,
    onUp: () -> Unit,
    onEinschalten: (Boolean) -> Unit,
    onLoeschen: (HistoryEntry) -> Unit,
    onWiederherstellen: (HistoryEntry) -> Unit,
    onAllesLoeschen: () -> Unit,
) {
    var askClear by rememberSaveable { mutableStateOf(false) }
    var askOff by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val copied = stringResource(R.string.history_copied)
    val deleted = stringResource(R.string.history_deleted)
    val undo = stringResource(R.string.undo)
    // Relative times ("vor 1 Minute") move on while the screen is open.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(DateUtils.MINUTE_IN_MILLIS)
            value = System.currentTimeMillis()
        }
    }

    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.history_title)) }, onUp = onUp) { padding ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                item(key = "switch") {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.history_switch)) },
                        supportingContent = { Text(stringResource(R.string.history_switch_text)) },
                        // Hidden until the setting is read, so it doesn't slide from off to on.
                        trailingContent = { if (!zustand.laedt) Switch(checked = zustand.eingeschaltet, onCheckedChange = null) },
                        // toggleable, not clickable: TalkBack then says whether it is on or off.
                        modifier = Modifier.toggleable(value = zustand.eingeschaltet, enabled = !zustand.laedt, role = Role.Switch) { on ->
                            // Switching off deletes everything; ask first when there is something to lose.
                            if (!on && zustand.eintraege.isNotEmpty()) askOff = true else onEinschalten(on)
                        },
                    )
                }
                if (zustand.eingeschaltet && !zustand.laedt && zustand.eintraege.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(R.string.history_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(zustand.eintraege, key = { it.id }) { entry ->
                    HistoryRow(
                        entry = entry,
                        now = now,
                        onCopy = {
                            scope.launch {
                                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Klartext", entry.text)))
                                snackbar.showSnackbar(copied)
                            }
                        },
                        onDelete = {
                            onLoeschen(entry)
                            scope.launch {
                                snackbar.currentSnackbarData?.dismiss()
                                val result = snackbar.showSnackbar(deleted, actionLabel = undo, duration = SnackbarDuration.Short)
                                if (result == SnackbarResult.ActionPerformed) onWiederherstellen(entry)
                            }
                        },
                    )
                }
                if (zustand.eintraege.isNotEmpty()) {
                    item(key = "clear") {
                        // Destructive actions in settings are gray, not in the accent color; the dialog asks first.
                        TextButton(
                            onClick = { askClear = true },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                            modifier = Modifier.padding(horizontal = 8.dp),
                        ) {
                            Text(stringResource(R.string.history_clear))
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding()))
        }
    }

    if (askOff) {
        AlertDialog(
            onDismissRequest = { askOff = false },
            title = { Text(stringResource(R.string.history_off_title)) },
            text = { Text(stringResource(R.string.history_off_text)) },
            confirmButton = { TextButton(onClick = { askOff = false; onEinschalten(false) }) { Text(stringResource(R.string.history_off_confirm)) } },
            dismissButton = { TextButton(onClick = { askOff = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text(stringResource(R.string.history_clear_title)) },
            confirmButton = { TextButton(onClick = { askClear = false; onAllesLoeschen() }) { Text(stringResource(R.string.history_clear)) } },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry, now: Long, onCopy: () -> Unit, onDelete: () -> Unit) {
    val time = DateUtils.getRelativeTimeSpanString(entry.createdAt, maxOf(now, entry.createdAt), DateUtils.MINUTE_IN_MILLIS).toString()
    val source = stringResource(if (entry.source == HistoryEntry.Source.SHARE) R.string.history_source_share else R.string.history_source_keyboard)
    ListItem(
        headlineContent = { Text(entry.text, maxLines = 4, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text("$time · ${modeLabel(entry.mode)} · $source") },
        trailingContent = {
            IconButton(onClick = onDelete) {
                Icon(KlartextIcons.Entfernen, contentDescription = stringResource(R.string.history_delete_entry, "$time, ${entry.text.take(40)}"))
            }
        },
        modifier = Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.history_copy), onClick = onCopy),
    )
}
