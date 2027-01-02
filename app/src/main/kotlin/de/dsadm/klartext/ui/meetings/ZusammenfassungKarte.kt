package de.dsadm.klartext.ui.meetings

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import de.dsadm.klartext.R
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.designsystem.KlartextShapes
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.meeting.SummaryFailure
import de.dsadm.klartext.meeting.SummaryStep
import de.dsadm.klartext.stt.meeting.MeetingSummary
import de.dsadm.klartext.ui.provider.kindLabel
import kotlinx.coroutines.launch

/** What the user can do about the summary. */
class ZusammenfassungAktionen(
    val onSchreiben: () -> Unit = {},
    val onZustimmen: () -> Unit = {},
    val onAblehnen: () -> Unit = {},
    val onAbbrechen: () -> Unit = {},
    val onAnbieter: () -> Unit = {},
)

/** The summary above the Abschrift: the offer to write one, the progress, the text, or why there is none. */
@Composable
internal fun ZusammenfassungKarte(
    zusammenfassung: Zusammenfassung,
    /** The names in the Abschrift now; the summary may still use older ones. */
    namen: Map<Int, String>,
    aktionen: ZusammenfassungAktionen,
    onTeilen: (String) -> Unit,
    modifier: Modifier,
) {
    val text = zusammenfassung.text
    val arbeitet = zusammenfassung.arbeitet
    Card(
        shape = KlartextShapes.Karte,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier,
    ) {
        Column(Modifier.padding(24.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringResource(R.string.summary_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            zusammenfassung.fehler?.let { Fehler(it, hatAlte = text != null, aktionen.onAnbieter) }
            if (arbeitet != null) Fortschritt(arbeitet, aktionen.onAbbrechen)
            if (text != null) {
                SelectionContainer { Text(text.text, style = MaterialTheme.typography.bodyLarge) }
                if (text.names != namen) Hinweis(stringResource(R.string.summary_old_names))
                if (arbeitet == null) Knoepfe(text.text, aktionen.onSchreiben, onTeilen)
            } else if (arbeitet == null) {
                Hinweis(stringResource(R.string.summary_intro))
                Button(onClick = aktionen.onSchreiben) { Text(stringResource(R.string.summary_start)) }
            }
        }
    }
}

@Composable
private fun Hinweis(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Fortschritt(arbeitet: SummaryStep.Working, onAbbrechen: () -> Unit) {
    val text = when (arbeitet) {
        is SummaryStep.Reading -> stringResource(R.string.summary_reading, arbeitet.part, arbeitet.parts)
        is SummaryStep.Writing -> stringResource(R.string.summary_writing)
    }
    Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    LinearProgressIndicator(Modifier.fillMaxWidth())
    arbeitet.minutes?.let { Hinweis(pluralStringResource(R.plurals.summary_wait, it, it)) }
    Hinweis(stringResource(R.string.summary_keep_open))
    OutlinedButton(onClick = onAbbrechen) { Text(stringResource(R.string.cancel)) }
}

@Composable
private fun Fehler(grund: SummaryFailure, hatAlte: Boolean, onAnbieter: () -> Unit) {
    Text(
        stringResource(grund.text()),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    if (hatAlte) Hinweis(stringResource(R.string.summary_kept))
    if (grund.brauchtAnbieterSeite) {
        OutlinedButton(onClick = onAnbieter) { Text(stringResource(R.string.summary_open_provider)) }
    }
}

@Composable
private fun Knoepfe(text: String, onNeu: () -> Unit, onTeilen: (String) -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember(text) { mutableStateOf(false) }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TextButton(onClick = onNeu) { Text(stringResource(R.string.summary_again)) }
        OutlinedButton(onClick = { onTeilen(text) }) { Text(stringResource(R.string.meeting_share)) }
        Button(onClick = {
            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Klartext", text))) }
            copied = true
        }) { Text(stringResource(if (copied) R.string.meeting_copied else R.string.meeting_copy)) }
    }
}

/** Asked once per Anbieter and address, before the first transcript goes there. */
@Composable
internal fun ZustimmungDialog(config: ProviderConfig, onJa: () -> Unit, onNein: () -> Unit) {
    // With an address of the user's own, e.g. a company proxy, only the address says where the text goes.
    val own = config.kind == ProviderKind.OPENAI_COMPATIBLE || config.baseUrl.trim().trimEnd('/') != config.kind.defaultBaseUrl
    val name = if (own) config.baseUrl.trim() else kindLabel(config.kind)
    AlertDialog(
        onDismissRequest = onNein,
        title = { Text(stringResource(R.string.summary_consent_title, name)) },
        text = { Text(stringResource(R.string.summary_consent_text, name)) },
        confirmButton = { TextButton(onClick = onJa) { Text(stringResource(R.string.summary_consent_yes)) } },
        dismissButton = { TextButton(onClick = onNein) { Text(stringResource(R.string.cancel)) } },
    )
}

private val SummaryFailure.brauchtAnbieterSeite: Boolean
    get() = when (this) {
        SummaryFailure.NoProvider -> true
        is SummaryFailure.Provider -> error !is ProviderError.RateLimited && error !is ProviderError.ModelFailed
        else -> false
    }

private fun SummaryFailure.text(): Int = when (this) {
    SummaryFailure.NoProvider -> R.string.summary_no_provider
    is SummaryFailure.NeedsConsent, SummaryFailure.Unexpected -> R.string.summary_failed
    SummaryFailure.TooLong -> R.string.summary_too_long
    is SummaryFailure.Provider -> when (error) {
        ProviderError.NoKey -> R.string.summary_no_key
        ProviderError.InvalidKey -> R.string.provider_error_invalid_key
        ProviderError.Unauthorized -> R.string.provider_error_unauthorized
        ProviderError.RateLimited -> R.string.provider_error_rate_limited
        ProviderError.Network -> R.string.summary_network
        ProviderError.CleartextNotAllowed -> R.string.provider_error_cleartext
        is ProviderError.Server -> R.string.provider_error_server
        ProviderError.BadResponse -> R.string.provider_error_bad_response
        ProviderError.ModelFailed -> R.string.provider_error_model_failed
        ProviderError.ModelMissing -> R.string.provider_error_model_missing
    }
}

@Preview
@Composable
private fun ZusammenfassungVorschau() {
    KlartextTheme {
        ZusammenfassungKarte(
            Zusammenfassung(
                MeetingSummary("Zusammenfassung\nEs ging um das Budget.\n\nTo-dos\n- Anna: Angebot einholen", 0),
                arbeitet = SummaryStep.Reading(2, 5, minutes = 6),
            ),
            namen = mapOf(0 to "Anna"),
            aktionen = ZusammenfassungAktionen(),
            onTeilen = {},
            modifier = Modifier,
        )
    }
}
