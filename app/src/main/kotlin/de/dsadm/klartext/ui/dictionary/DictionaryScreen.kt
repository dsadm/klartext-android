package de.dsadm.klartext.ui.dictionary

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.core.support.GermanVariant
import de.dsadm.klartext.core.text.TermReplacement
import de.dsadm.klartext.designsystem.KlartextIcons
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DictionaryScreen(onUp: () -> Unit, viewModel: DictionaryViewModel = hiltViewModel()) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingImport by remember { mutableStateOf<android.net.Uri?>(null) }
    var pendingExport by remember { mutableStateOf<android.net.Uri?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pendingImport = it }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { pendingExport = it }

    LaunchedEffect(pendingImport) {
        val uri = pendingImport ?: return@LaunchedEffect
        val text = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
        }
        if (text != null) viewModel.importieren(text)
        pendingImport = null
    }
    LaunchedEffect(pendingExport) {
        val uri = pendingExport ?: return@LaunchedEffect
        val text = viewModel.exportText()
        withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text) } }
        }
        pendingExport = null
    }

    DictionaryInhalt(
        zustand = zustand,
        onUp = onUp,
        onBegriffHinzufuegen = viewModel::begriffHinzufuegen,
        onBegriffEntfernen = viewModel::begriffEntfernen,
        onErsetzungSpeichern = viewModel::ersetzungSpeichern,
        onErsetzungEntfernen = viewModel::ersetzungEntfernen,
        onSchreibweise = viewModel::schreibweiseSetzen,
        onImportieren = { importLauncher.launch(arrayOf("text/*")) },
        onExportieren = { exportLauncher.launch("klartext-woerterbuch.txt") },
        onImportErgebnisGezeigt = viewModel::importErgebnisGezeigt,
    )
}

@Composable
fun DictionaryInhalt(
    zustand: DictionaryZustand,
    onUp: () -> Unit,
    onBegriffHinzufuegen: (String) -> Unit,
    onBegriffEntfernen: (String) -> Unit,
    /** Spoken, written, and the id of the rule being edited (null: a new one). */
    onErsetzungSpeichern: (String, String, String?) -> Unit,
    onErsetzungEntfernen: (TermReplacement) -> Unit,
    onSchreibweise: (GermanVariant) -> Unit,
    onImportieren: () -> Unit,
    onExportieren: () -> Unit,
    onImportErgebnisGezeigt: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    var addTerm by rememberSaveable { mutableStateOf(false) }
    var addRule by rememberSaveable { mutableStateOf(false) }
    var editRule by rememberSaveable { mutableStateOf<String?>(null) }
    var pickVariant by rememberSaveable { mutableStateOf(false) }

    val importText = zustand.importErgebnis?.let { result ->
        when (result) {
            is ImportErgebnis.Hinzugefuegt -> stringResource(
                R.string.dictionary_import_added,
                pluralStringResource(R.plurals.terms, result.terms, result.terms),
                pluralStringResource(R.plurals.replacements, result.replacements, result.replacements),
            )
            ImportErgebnis.NichtsNeues -> stringResource(R.string.dictionary_import_nothing_new)
            ImportErgebnis.KeinWoerterbuch -> stringResource(R.string.dictionary_import_invalid)
        }
    }
    LaunchedEffect(importText) {
        if (importText != null) {
            snackbar.showSnackbar(importText)
            onImportErgebnisGezeigt()
        }
    }

    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.dictionary_title)) }, onUp = onUp) { padding ->
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                item(key = "variant") {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.dictionary_variant)) },
                        supportingContent = { Text(variantLabel(zustand.germanVariant)) },
                        modifier = Modifier.clickable(role = Role.Button) { pickVariant = true },
                    )
                }
                item(key = "terms-header") { SectionHeader(stringResource(R.string.dictionary_terms)) }
                if (!zustand.laedt && zustand.terms.isEmpty()) {
                    item(key = "terms-empty") { EmptyHint(stringResource(R.string.dictionary_terms_empty)) }
                }
                items(zustand.terms, key = { "t:$it" }) { term ->
                    val description = stringResource(R.string.dictionary_remove_term, term)
                    ListItem(
                        headlineContent = { Text(term) },
                        trailingContent = {
                            IconButton(onClick = { onBegriffEntfernen(term) }) {
                                Icon(KlartextIcons.Entfernen, contentDescription = description)
                            }
                        },
                    )
                }
                item(key = "terms-add") {
                    AddRow(stringResource(R.string.dictionary_add_term)) { addTerm = true }
                }
                item(key = "rules-header") { SectionHeader(stringResource(R.string.dictionary_replacements)) }
                if (!zustand.laedt && zustand.replacements.isEmpty()) {
                    item(key = "rules-empty") { EmptyHint(stringResource(R.string.dictionary_replacements_empty)) }
                }
                items(zustand.replacements, key = { "r:${it.id}" }) { rule ->
                    val description = stringResource(R.string.dictionary_remove_replacement, rule.spoken)
                    ListItem(
                        headlineContent = { Text(rule.written, maxLines = 4, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(stringResource(R.string.dictionary_spoken, rule.spoken)) },
                        trailingContent = {
                            IconButton(onClick = { onErsetzungEntfernen(rule) }) {
                                Icon(KlartextIcons.Entfernen, contentDescription = description)
                            }
                        },
                        modifier = Modifier.clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.dictionary_edit_replacement),
                        ) { editRule = rule.id },
                    )
                }
                item(key = "rules-add") {
                    AddRow(stringResource(R.string.dictionary_add_replacement)) { addRule = true }
                }
                item(key = "transfer") {
                    HorizontalDivider(Modifier.padding(top = 16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(onClick = onImportieren) { Text(stringResource(R.string.dictionary_import)) }
                        OutlinedButton(onClick = onExportieren) { Text(stringResource(R.string.dictionary_export)) }
                    }
                    Text(
                        stringResource(R.string.dictionary_footer),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding()))
        }
    }

    if (addTerm) {
        TextInputDialog(
            title = stringResource(R.string.dictionary_add_term),
            labels = listOf(stringResource(R.string.dictionary_term_label)),
            onDismiss = { addTerm = false },
            onConfirm = { values -> onBegriffHinzufuegen(values[0]); addTerm = false },
        )
    }
    val ruleLabels = listOf(stringResource(R.string.dictionary_spoken_label), stringResource(R.string.dictionary_written_label))
    if (addRule) {
        TextInputDialog(
            title = stringResource(R.string.dictionary_add_replacement),
            labels = ruleLabels,
            lastMultiLine = true,
            onDismiss = { addRule = false },
            onConfirm = { values -> onErsetzungSpeichern(values[0], values[1], null); addRule = false },
        )
    }
    editRule?.let { id ->
        // Not there yet: the list is still loading after process death.
        val rule = zustand.replacements.firstOrNull { it.id == id } ?: return@let
        TextInputDialog(
            title = stringResource(R.string.dictionary_edit_replacement),
            labels = ruleLabels,
            initial = listOf(rule.spoken, rule.written),
            lastMultiLine = true,
            confirmLabel = stringResource(R.string.save),
            onDismiss = { editRule = null },
            onConfirm = { values -> onErsetzungSpeichern(values[0], values[1], id); editRule = null },
        )
    }
    if (pickVariant) {
        AlertDialog(
            onDismissRequest = { pickVariant = false },
            title = { Text(stringResource(R.string.dictionary_variant)) },
            text = {
                Column(Modifier.selectableGroup()) {
                    GermanVariant.entries.forEach { variant ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = variant == zustand.germanVariant,
                                    role = Role.RadioButton,
                                    onClick = { onSchreibweise(variant); pickVariant = false },
                                )
                                .padding(vertical = 12.dp),
                        ) {
                            RadioButton(selected = variant == zustand.germanVariant, onClick = null)
                            Text(variantLabel(variant), Modifier.padding(start = 16.dp))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pickVariant = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun variantLabel(variant: GermanVariant): String = when (variant) {
    GermanVariant.AUTOMATIC -> stringResource(
        if (GermanVariant.systemIsSwiss) R.string.variant_automatic_swiss else R.string.variant_automatic_german,
    )
    GermanVariant.STANDARD -> stringResource(R.string.variant_standard)
    GermanVariant.SWISS -> stringResource(R.string.variant_swiss)
}

@Composable
private fun SectionHeader(text: String) {
    Column {
        HorizontalDivider(Modifier.padding(top = 8.dp))
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
        )
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun AddRow(label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(KlartextIcons.Plus, contentDescription = null) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    labels: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    initial: List<String> = List(labels.size) { "" },
    lastMultiLine: Boolean = false,
    confirmLabel: String = stringResource(R.string.add),
) {
    var values by rememberSaveable { mutableStateOf(initial) }
    val complete = values.all { it.isNotBlank() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            // Scrolls, so a long signature stays reachable above the keyboard.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                labels.forEachIndexed { index, label ->
                    val multiLine = lastMultiLine && index == labels.lastIndex
                    OutlinedTextField(
                        value = values[index],
                        onValueChange = { new -> values = values.toMutableList().also { it[index] = new } },
                        label = { Text(label) },
                        singleLine = !multiLine,
                        maxLines = if (multiLine) 8 else 1,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            imeAction = when {
                                multiLine -> ImeAction.Default
                                index == labels.lastIndex -> ImeAction.Done
                                else -> ImeAction.Next
                            },
                        ),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(values) }, enabled = complete) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
