package de.dsadm.klartext.ui.provider

import androidx.compose.material3.Checkbox
import androidx.compose.foundation.selection.toggleable
import android.app.ActivityManager
import de.dsadm.klartext.ui.common.llmStatusText
import de.dsadm.klartext.llm.model.LlmModels
import de.dsadm.klartext.llm.model.LlmModelStatus
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.LinearProgressIndicator
import android.text.format.Formatter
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
import androidx.compose.foundation.layout.FlowRow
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
import de.dsadm.klartext.ui.common.GemmaConsentText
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
        onModellLaden = viewModel::modellLaden,
        onModellLoeschen = viewModel::modellLoeschen,
    )
    LifecycleResumeEffect(Unit) {
        viewModel.modellVerfolgen()
        onPauseOrDispose { }
    }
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
    /** Removes the provider; true also deletes the on-device model. */
    onEntfernen: (Boolean) -> Unit,
    onGespeichertGesehen: () -> Unit,
    onModellLaden: () -> Unit = {},
    onModellLoeschen: () -> Unit = {},
) {
    var pickKind by rememberSaveable { mutableStateOf(false) }
    var askRemove by rememberSaveable { mutableStateOf(false) }
    var removeModel by rememberSaveable { mutableStateOf(true) }
    val onDevice = zustand.kind == ProviderKind.ON_DEVICE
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
                stringResource(if (onDevice) R.string.provider_intro_device else R.string.provider_intro),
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
            if (kind == ProviderKind.ON_DEVICE) {
                GeraetModell(
                    status = zustand.geraetModell,
                    eingerichtet = zustand.eingerichtet,
                    onLaden = onModellLaden,
                    onLoeschen = onModellLoeschen,
                    onSpeichern = onSpeichern,
                    onEntfernen = { askRemove = true },
                )
            } else if (kind != null) {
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
                stringResource(if (onDevice) R.string.provider_footer_device else R.string.provider_footer),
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
            text = {
                if (onDevice) {
                    // The model takes 2.5 GB; removing the provider alone would leave it behind unseen.
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.provider_remove_text_device))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.toggleable(value = removeModel, role = Role.Checkbox) { removeModel = it },
                        ) {
                            Checkbox(checked = removeModel, onCheckedChange = null)
                            Text(
                                stringResource(R.string.provider_remove_model, Formatter.formatShortFileSize(LocalContext.current, LlmModels.gemma3_4b.sizeBytes)),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                } else {
                    Text(stringResource(R.string.provider_remove_text))
                }
            },
            confirmButton = {
                TextButton(onClick = { askRemove = false; onEntfernen(onDevice && removeModel) }) { Text(stringResource(R.string.provider_remove)) }
            },
            dismissButton = { TextButton(onClick = { askRemove = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun kindLabel(kind: ProviderKind): String = when (kind) {
    ProviderKind.OPENAI_COMPATIBLE -> stringResource(R.string.provider_kind_custom)
    ProviderKind.ON_DEVICE -> stringResource(R.string.provider_kind_device)
    else -> kind.displayName
}

@Composable
private fun testText(test: TestErgebnis): String = stringResource(
    when (test) {
        TestErgebnis.Laeuft -> R.string.provider_test_running
        TestErgebnis.Ok -> R.string.provider_test_ok
        is TestErgebnis.Fehler -> when (test.error) {
            ProviderError.NoKey -> R.string.provider_error_no_key
            ProviderError.InvalidKey -> R.string.provider_error_invalid_key
            ProviderError.Unauthorized -> R.string.provider_error_unauthorized
            ProviderError.RateLimited -> R.string.provider_error_rate_limited
            ProviderError.Network -> R.string.provider_error_network
            ProviderError.CleartextNotAllowed -> R.string.provider_error_cleartext
            is ProviderError.Server -> R.string.provider_error_server
            ProviderError.BadResponse -> R.string.provider_error_bad_response
            ProviderError.ModelFailed -> R.string.provider_error_model_failed
            ProviderError.ModelMissing -> R.string.provider_error_model_missing
        }
    },
)

/** Gemma on the phone: no address and no key, only the download with consent. */
@Composable
private fun GeraetModell(
    status: LlmModelStatus,
    eingerichtet: Boolean,
    onLaden: () -> Unit,
    onLoeschen: () -> Unit,
    onSpeichern: () -> Unit,
    onEntfernen: () -> Unit,
) {
    var askConsent by rememberSaveable { mutableStateOf(false) }
    var askDelete by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val size = Formatter.formatShortFileSize(context, LlmModels.gemma3_4b.sizeBytes)
    // Gemma 3 4B needs about 5 GB while it runs; below 8 GB of RAM it will hardly work.
    val ramBytes = remember {
        context.getSystemService(ActivityManager::class.java)?.let { am ->
            ActivityManager.MemoryInfo().also(am::getMemoryInfo).totalMem
        } ?: 0L
    }
    val wenigSpeicher = ramBytes in 1 until MIN_RAM_BYTES
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(stringResource(R.string.provider_device_intro), style = MaterialTheme.typography.bodyMedium)
        Text(
            llmStatusText(status),
            style = MaterialTheme.typography.bodyLarge,
            // Announce changes of state, not every step of the download progress.
            modifier = if (status is LlmModelStatus.Downloading) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        when (status) {
            is LlmModelStatus.Downloading -> LinearProgressIndicator(
                progress = { if (status.totalBytes > 0) status.downloadedBytes.toFloat() / status.totalBytes else 0f },
                modifier = Modifier.fillMaxWidth(),
            )
            LlmModelStatus.Verifying, LlmModelStatus.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> Unit
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (status) {
                LlmModelStatus.NotLoaded, is LlmModelStatus.Failed -> OutlinedButton(onClick = { askConsent = true }) {
                    Text(stringResource(if (status is LlmModelStatus.Failed) R.string.model_retry else R.string.provider_device_load, size))
                }
                LlmModelStatus.Ready -> OutlinedButton(onClick = { askDelete = true }) { Text(stringResource(R.string.model_delete)) }
                is LlmModelStatus.Downloading -> OutlinedButton(onClick = onLoeschen) { Text(stringResource(R.string.model_cancel)) }
                else -> Unit
            }
            // Only a loaded model can be the Anbieter; until then there is nothing to save.
            if (status == LlmModelStatus.Ready) Button(onClick = onSpeichern) { Text(stringResource(R.string.provider_save)) }
        }
        if (status != LlmModelStatus.Ready && !eingerichtet) {
            Text(
                stringResource(R.string.provider_device_save_later),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (eingerichtet) {
            TextButton(onClick = onEntfernen) { Text(stringResource(R.string.provider_remove)) }
        }
    }
    if (askConsent) {
        AlertDialog(
            onDismissRequest = { askConsent = false },
            title = { Text(stringResource(R.string.labor_consent_title, LlmModels.gemma3_4b.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (wenigSpeicher) {
                        Text(
                            stringResource(R.string.provider_device_low_ram, Formatter.formatShortFileSize(context, ramBytes)),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    GemmaConsentText(size)
                }
            },
            confirmButton = { TextButton(onClick = { askConsent = false; onLaden() }) { Text(stringResource(R.string.labor_load)) } },
            dismissButton = { TextButton(onClick = { askConsent = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text(stringResource(R.string.labor_delete_title, LlmModels.gemma3_4b.name)) },
            text = { Text(stringResource(R.string.labor_delete_text)) },
            confirmButton = { TextButton(onClick = { askDelete = false; onLoeschen() }) { Text(stringResource(R.string.model_delete)) } },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Below this, Gemma 3 4B (about 5 GB while running) will hardly work; phones report a bit less than they have. */
private const val MIN_RAM_BYTES = 7_500_000_000L
