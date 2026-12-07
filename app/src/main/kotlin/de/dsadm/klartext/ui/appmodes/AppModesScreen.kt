package de.dsadm.klartext.ui.appmodes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.designsystem.KlartextIcons
import de.dsadm.klartext.ui.common.RadioDialog
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold
import de.dsadm.klartext.ui.common.modeLabel

@Composable
fun AppModesScreen(onUp: () -> Unit, onAppHinzufuegen: () -> Unit, viewModel: AppModesViewModel = hiltViewModel()) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    AppModesInhalt(
        zustand = zustand,
        onUp = onUp,
        onStandard = viewModel::standardSetzen,
        onZuordnen = viewModel::zuordnen,
        onEntfernen = viewModel::entfernen,
        onAppHinzufuegen = onAppHinzufuegen,
    )
}

@Composable
fun AppModesInhalt(
    zustand: AppModesZustand,
    onUp: () -> Unit,
    onStandard: (Mode) -> Unit,
    onZuordnen: (String, Mode) -> Unit,
    onEntfernen: (String) -> Unit,
    onAppHinzufuegen: () -> Unit,
) {
    var pickDefault by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.appmodes_title)) }, onUp = onUp) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
        ) {
            item(key = "default") {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.appmodes_default)) },
                    supportingContent = { Text(modeLabel(zustand.defaultMode)) },
                    modifier = Modifier.clickable(role = Role.Button) { pickDefault = true },
                )
            }
            item(key = "apps-header") {
                Column {
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                    Text(
                        stringResource(R.string.appmodes_apps),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
                    )
                }
            }
            items(zustand.zuordnungen, key = { it.packageName }) { row ->
                ListItem(
                    headlineContent = { Text(row.label) },
                    supportingContent = {
                        Text(
                            if (row.installed) modeLabel(row.mode)
                            else stringResource(R.string.appmodes_not_installed, modeLabel(row.mode)),
                        )
                    },
                    modifier = Modifier.clickable(role = Role.Button) { editing = row.packageName },
                )
            }
            item(key = "add") {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.appmodes_add)) },
                    leadingContent = { Icon(KlartextIcons.Plus, contentDescription = null) },
                    modifier = Modifier.clickable(role = Role.Button, onClick = onAppHinzufuegen),
                )
            }
            item(key = "footer") {
                HorizontalDivider(Modifier.padding(top = 8.dp))
                Text(
                    stringResource(R.string.appmodes_footer),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }

    if (pickDefault) {
        RadioDialog(
            title = stringResource(R.string.appmodes_default),
            options = Mode.entries,
            selected = zustand.defaultMode,
            label = { modeLabel(it) },
            onSelect = { onStandard(it); pickDefault = false },
            onDismiss = { pickDefault = false },
            dismissLabel = stringResource(R.string.cancel),
        )
    }
    editing?.let { pkg ->
        val row = zustand.zuordnungen.firstOrNull { it.packageName == pkg }
        if (row == null) {
            editing = null
        } else {
            RadioDialog(
                title = row.label,
                options = Mode.entries,
                selected = row.mode,
                label = { modeLabel(it) },
                onSelect = { onZuordnen(pkg, it); editing = null },
                onDismiss = { editing = null },
                dismissLabel = stringResource(R.string.cancel),
                extraAction = {
                    TextButton(onClick = { onEntfernen(pkg); editing = null }) {
                        Text(stringResource(R.string.appmodes_remove))
                    }
                },
            )
        }
    }
}
