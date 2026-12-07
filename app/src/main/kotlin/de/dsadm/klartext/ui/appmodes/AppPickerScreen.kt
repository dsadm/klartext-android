package de.dsadm.klartext.ui.appmodes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.ui.common.RadioDialog
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold
import de.dsadm.klartext.ui.common.modeLabel

/** Pick an app, then its mode; returns to the list afterwards. */
@Composable
fun AppPickerScreen(onUp: () -> Unit, viewModel: AppModesViewModel = hiltViewModel()) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val apps = zustand.verfuegbar.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }

    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.appmodes_add)) }, onUp = onUp) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
        ) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.appmodes_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
            if (zustand.laedt) {
                item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
            } else if (apps.isEmpty()) {
                item(key = "empty") { Text(stringResource(R.string.appmodes_no_apps), Modifier.padding(16.dp)) }
            }
            items(apps, key = { it.packageName }) { app ->
                ListItem(
                    headlineContent = { Text(app.label) },
                    modifier = Modifier.clickable(role = Role.Button) { chosen = app.packageName },
                )
            }
        }
    }

    chosen?.let { pkg ->
        RadioDialog(
            title = zustand.verfuegbar.firstOrNull { it.packageName == pkg }?.label ?: pkg,
            options = Mode.entries,
            selected = null,
            label = { modeLabel(it) },
            onSelect = { viewModel.zuordnen(pkg, it); chosen = null; onUp() },
            onDismiss = { chosen = null },
            dismissLabel = stringResource(R.string.cancel),
        )
    }
}
