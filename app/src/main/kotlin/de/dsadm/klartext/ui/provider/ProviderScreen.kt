package de.dsadm.klartext.ui.provider

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalView
import android.view.View
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.ai.ProviderError
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.ui.common.RadioDialog
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold

@Composable
fun ProviderScreen(onUp: () -> Unit, viewModel: ProviderViewModel = hiltViewModel()) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    ProviderInhalt(
        zustand = zustand,
        onUp = onUp,
        onArt = viewModel::artWaehlen,
        onAdresse = viewModel::adresseSetzen,
        onModell = viewModel::modellSetzen,
        onSchluessel = viewModel::schluesselSetzen,
        onTesten = viewModel::testen,
        onSpeichern = viewModel::speichern,
        onEntfernen = viewModel::entfernen,
        onGespeichertGesehen = viewModel::gespeichertGesehen,
    )
}

@Composable
fun ProviderInhalt(
    zustand: ProviderZustand,
    onUp: () -> Unit,
    onArt: (ProviderKind) -> Unit,
    onAdresse: (String) -> Unit,
    onModell: (String) -> Unit,
    onSchluessel: (String) -> Unit,
    onTesten: () -> Unit,
    onSpeichern: () -> Unit,
    onEntfernen: () -> Unit,
    onGespeichertGesehen: () -> Unit,
) {
    var pickKind by rememberSaveable { mutableStateOf(false) }
    var askRemove by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    // Deliberately not rememberSaveable: the key must not end up in the saved instance state.
    val keyField = remember { TextFieldState() }
    LaunchedEffect(keyField) { snapshotFlow { keyField.text.toString() }.collect(onSchluessel) }
    LaunchedEffect(zustand.schluessel) { if (zustand.schluessel.isEmpty()) keyField.clearText() }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    // The key field is a password field, so Android's password manager would offer to make up a
    // "strong password" and to save the key. An API key is neither: keep autofill off this screen.
    val view = LocalView.current
    DisposableEffect(view) {
        val before = view.importantForAutofill
        view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        onDispose { view.importantForAutofill = before }
    }
    val savedText = stringResource(R.string.provider_saved)
    LaunchedEffect(zustand.gespeichert) {
        if (zustand.gespeichert) {
            snackbar.showSnackbar(savedText)
            onGespeichertGesehen()
        }
    }

    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.provider_title)) }, onUp = onUp) { padding ->
      Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                stringResource(R.string.provider_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.provider_kind)) },
                supportingContent = { Text(zustand.kind?.let { kindLabel(it) } ?: stringResource(R.string.provider_none)) },
                modifier = Modifier.clickable(role = Role.Button, enabled = !zustand.laedt) { pickKind = true },
            )
            val kind = zustand.kind
            if (kind != null) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    OutlinedTextField(
                        value = zustand.baseUrl,
                        onValueChange = onAdresse,
                        label = { Text(stringResource(R.string.provider_address)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = zustand.model,
                        onValueChange = onModell,
                        label = { Text(stringResource(R.string.provider_model)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedSecureTextField(
                        state = keyField,
                        label = { Text(stringResource(if (kind.requiresKey) R.string.provider_key else R.string.provider_key_optional)) },
                        placeholder = if (zustand.schluesselGespeichert) {
                            { Text(stringResource(R.string.provider_key_stored)) }
                        } else {
                            null
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // Keys are copied from the provider's website; the Klartext keyboard has no letter keys.
                    TextButton(onClick = {
                        scope.launch {
                            val text = clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
                            if (!text.isNullOrBlank()) keyField.setTextAndPlaceCursorAtEnd(text.toString().trim())
                        }
                    }) { Text(stringResource(R.string.provider_key_paste)) }
                    zustand.test?.let { test ->
                        Text(
                            testText(test),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (test is TestErgebnis.Fehler) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onTesten, enabled = zustand.test != TestErgebnis.Laeuft) {
                            Text(stringResource(R.string.provider_test))
                        }
                        Button(onClick = onSpeichern) { Text(stringResource(R.string.provider_save)) }
                    }
                    if (zustand.eingerichtet) {
                        TextButton(onClick = { askRemove = true }) { Text(stringResource(R.string.provider_remove)) }
                    }
                }
            }
            Text(
                stringResource(R.string.provider_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding()))
      }
    }

    if (pickKind) {
        RadioDialog(
            title = stringResource(R.string.provider_kind),
            options = ProviderKind.entries,
            selected = zustand.kind,
            label = { kindLabel(it) },
            onSelect = { onArt(it); pickKind = false },
            onDismiss = { pickKind = false },
            dismissLabel = stringResource(R.string.cancel),
        )
    }
    if (askRemove) {
        AlertDialog(
            onDismissRequest = { askRemove = false },
            title = { Text(stringResource(R.string.provider_remove_title)) },
            text = { Text(stringResource(R.string.provider_remove_text)) },
            confirmButton = {
                TextButton(onClick = { askRemove = false; onEntfernen() }) { Text(stringResource(R.string.provider_remove)) }
            },
            dismissButton = { TextButton(onClick = { askRemove = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun kindLabel(kind: ProviderKind): String =
    if (kind == ProviderKind.OPENAI_COMPATIBLE) stringResource(R.string.provider_kind_custom) else kind.displayName

@Composable
private fun testText(test: TestErgebnis): String = stringResource(
    when (test) {
        TestErgebnis.Laeuft -> R.string.provider_test_running
        TestErgebnis.Ok -> R.string.provider_test_ok
        is TestErgebnis.Fehler -> when (test.error) {
            ProviderError.NoKey -> R.string.provider_error_no_key
            ProviderError.Unauthorized -> R.string.provider_error_unauthorized
            ProviderError.RateLimited -> R.string.provider_error_rate_limited
            ProviderError.Network -> R.string.provider_error_network
            ProviderError.CleartextNotAllowed -> R.string.provider_error_cleartext
            is ProviderError.Server -> R.string.provider_error_server
            ProviderError.BadResponse -> R.string.provider_error_bad_response
        }
    },
)
