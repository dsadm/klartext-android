package de.dsadm.klartext.ui.dictations

import android.content.ClipData
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.data.KeptDictation
import de.dsadm.klartext.designsystem.KlartextShapes
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.share.fallbackText
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold
import kotlinx.coroutines.launch

@Composable
fun KeptDictationsScreen(onUp: () -> Unit, onModel: () -> Unit, viewModel: KeptDictationsViewModel = hiltViewModel()) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    KeptDictationsInhalt(zustand, onUp, onModel, viewModel::nochmal, viewModel::loeschen)
}

@Composable
fun KeptDictationsInhalt(
    zustand: KeptDictationsZustand,
    onUp: () -> Unit,
    onModel: () -> Unit,
    onNochmal: (String) -> Unit,
    onLoeschen: (String) -> Unit,
) {
    var fragtNach by rememberSaveable { mutableStateOf<String?>(null) }
    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.kept_title)) }, onUp = onUp) { padding ->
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
            if (!zustand.laedt) {
                item(key = "erklaerung") {
                    Text(
                        stringResource(if (zustand.diktate.isEmpty()) R.string.kept_empty else R.string.kept_intro),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = wide,
                    )
                }
            }
            zustand.misserfolg?.let { grund ->
                item(key = "misserfolg") {
                    Column(wide, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(grund.text()),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        if (grund == Misserfolg.MODELL_FEHLT) {
                            Button(onClick = onModel) { Text(stringResource(R.string.meeting_open_model)) }
                        }
                    }
                }
            }
            items(zustand.diktate, key = { it.id }) { diktat ->
                if (diktat.transcribed) {
                    // Without a text only for the moment until it is read.
                    zustand.texte[diktat.id]?.let { text ->
                        val rueckfall = zustand.rueckfaelle[diktat.id]?.let { stringResource(fallbackText(it)) }
                        TextKarte(diktat, text, rueckfall, onLoeschen = { onLoeschen(diktat.id) }, wide)
                    }
                    return@items
                }
                DiktatKarte(
                    diktat,
                    arbeitet = zustand.arbeitetAn == diktat.id,
                    frei = zustand.arbeitetAn == null,
                    onNochmal = { onNochmal(diktat.id) },
                    onLoeschen = { fragtNach = diktat.id },
                    modifier = wide,
                )
            }
        }
    }
    fragtNach?.let { id ->
        AlertDialog(
            onDismissRequest = { fragtNach = null },
            title = { Text(stringResource(R.string.kept_delete_title)) },
            text = { Text(stringResource(R.string.kept_delete_text)) },
            confirmButton = { TextButton(onClick = { fragtNach = null; onLoeschen(id) }) { Text(stringResource(R.string.kept_delete)) } },
            dismissButton = { TextButton(onClick = { fragtNach = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Karte(modifier: Modifier, content: @Composable () -> Unit) = Card(
    shape = KlartextShapes.Karte,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    modifier = modifier,
) {
    Column(Modifier.padding(24.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) { content() }
}

@Composable
private fun DiktatKarte(
    diktat: KeptDictation,
    arbeitet: Boolean,
    frei: Boolean,
    onNochmal: () -> Unit,
    onLoeschen: () -> Unit,
    modifier: Modifier,
) {
    val zeit = zeit(diktat)
    Karte(modifier) {
        Text(stringResource(R.string.kept_from, zeit), style = MaterialTheme.typography.titleMedium)
        if (arbeitet) {
            Text(
                stringResource(R.string.kept_working),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            val loeschen = stringResource(R.string.kept_delete_action, zeit)
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedButton(onClick = onLoeschen, modifier = Modifier.semantics { contentDescription = loeschen }) {
                    Text(stringResource(R.string.kept_delete))
                }
                Button(onClick = onNochmal, enabled = frei) { Text(stringResource(R.string.kept_again)) }
            }
        }
    }
}

@Composable
private fun zeit(diktat: KeptDictation): String = DateUtils.formatDateTime(
    LocalContext.current,
    diktat.createdAt,
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL,
)

@Composable
private fun TextKarte(diktat: KeptDictation, text: String, rueckfall: String?, onLoeschen: () -> Unit, modifier: Modifier) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember(text) { mutableStateOf(false) }
    val zeit = zeit(diktat)
    val loeschen = stringResource(R.string.kept_delete_text_action, zeit)
    Karte(modifier) {
        Text(stringResource(R.string.kept_from, zeit), style = MaterialTheme.typography.titleMedium)
        SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge) }
        rueckfall?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(
            stringResource(R.string.kept_done),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedButton(onClick = onLoeschen, modifier = Modifier.semantics { contentDescription = loeschen }) {
                Text(stringResource(R.string.kept_delete))
            }
            Button(onClick = {
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Klartext", text))) }
                copied = true
            }) { Text(stringResource(if (copied) R.string.history_copied else R.string.history_copy)) }
        }
    }
}

private fun Misserfolg.text(): Int = when (this) {
    Misserfolg.MODELL_FEHLT -> R.string.kept_failed_model
    Misserfolg.NICHTS_GEHOERT -> R.string.kept_failed_silent
    Misserfolg.FEHLER -> R.string.kept_failed
    Misserfolg.WEG -> R.string.kept_failed_gone
}

@Preview
@Composable
private fun KeptDictationsVorschau() {
    KlartextTheme {
        KeptDictationsInhalt(
            KeptDictationsZustand(
                laedt = false,
                diktate = listOf(KeptDictation("a", 1_765_000_000_000), KeptDictation("b", 1_765_000_000_000, transcribed = true)),
                texte = mapOf("b" to "Ich komme morgen etwas später."),
            ),
            onUp = {}, onModel = {}, onNochmal = {}, onLoeschen = {},
        )
    }
}
