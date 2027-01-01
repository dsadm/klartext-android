package de.dsadm.klartext.ui.modes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold

/** Name and instruction of one own mode; [id] null makes a new one. */
@Composable
fun ModeEditScreen(id: String?, onUp: () -> Unit, viewModel: OwnModesViewModel = hiltViewModel()) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    val mode = zustand.modi.firstOrNull { it.id == id }
    if (id != null && mode == null) {
        SettingsScaffold(title = { ScreenTitle(stringResource(R.string.modes_edit)) }, onUp = onUp) { padding ->
            if (zustand.laedt) LinearProgressIndicator(Modifier.padding(padding).fillMaxWidth())
        }
        // Deleted, here or on another page.
        LaunchedEffect(zustand.laedt) { if (!zustand.laedt) onUp() }
        return
    }
    ModeEditInhalt(
        mode = mode,
        onUp = onUp,
        onSpeichern = { name, instruction -> viewModel.speichern(id, name, instruction); onUp() },
        // The page closes by itself once the mode is gone.
        onLoeschen = { if (id != null) viewModel.loeschen(id) },
    )
}

@Composable
fun ModeEditInhalt(mode: Mode.Custom?, onUp: () -> Unit, onSpeichern: (String, String) -> Unit, onLoeschen: () -> Unit) {
    // Saveable, so what was typed survives rotation and process death.
    var name by rememberSaveable { mutableStateOf(mode?.name.orEmpty()) }
    var instruction by rememberSaveable { mutableStateOf(mode?.instruction.orEmpty()) }
    var askDelete by rememberSaveable { mutableStateOf(false) }
    var askDiscard by rememberSaveable { mutableStateOf(false) }
    val changed = name != mode?.name.orEmpty() || instruction != mode?.instruction.orEmpty()
    BackHandler(enabled = changed) { askDiscard = true }

    SettingsScaffold(
        title = { ScreenTitle(stringResource(if (mode == null) R.string.modes_add else R.string.modes_edit)) },
        onUp = { if (changed) askDiscard = true else onUp() },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val wide = Modifier.widthIn(max = 600.dp).fillMaxWidth()
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.modes_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                modifier = wide,
            )
            OutlinedTextField(
                value = instruction,
                onValueChange = { instruction = it },
                label = { Text(stringResource(R.string.modes_instruction)) },
                supportingText = { Text(stringResource(R.string.modes_instruction_hint)) },
                minLines = 6,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = wide,
            )
            Text(
                stringResource(R.string.modes_rules),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = wide,
            )
            Button(
                onClick = { onSpeichern(name, instruction) },
                enabled = name.isNotBlank() && instruction.isNotBlank(),
                modifier = wide,
            ) { Text(stringResource(R.string.save)) }
            if (mode != null) {
                TextButton(
                    onClick = { askDelete = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                ) { Text(stringResource(R.string.modes_delete)) }
            }
        }
    }

    if (askDelete && mode != null) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text(stringResource(R.string.modes_delete_title, mode.name)) },
            text = { Text(stringResource(R.string.modes_delete_text)) },
            confirmButton = { TextButton(onClick = { askDelete = false; onLoeschen() }) { Text(stringResource(R.string.modes_delete)) } },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text(stringResource(R.string.modes_discard_title)) },
            confirmButton = { TextButton(onClick = { askDiscard = false; onUp() }) { Text(stringResource(R.string.modes_discard)) } },
            dismissButton = { TextButton(onClick = { askDiscard = false }) { Text(stringResource(R.string.modes_keep_editing)) } },
        )
    }
}

@Preview
@Composable
private fun ModeEditVorschau() {
    KlartextTheme { ModeEditInhalt(Mode.Custom("a", "Als E-Mail", "Schreib daraus eine E-Mail."), {}, { _, _ -> }, {}) }
}
