package de.dsadm.klartext.ui.modes

import androidx.annotation.StringRes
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.dsadm.klartext.R
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.designsystem.KlartextIcons
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.ui.common.ScreenTitle
import de.dsadm.klartext.ui.common.SettingsScaffold

/**
 * Ready-made own modes, in the language of the app. Names and instructions come from Blitztext
 * (MIT). Its template "Antworten" is missing on purpose: it needs the text around the cursor,
 * which Klartext never sends.
 */
enum class Vorlage(@StringRes val titel: Int, @StringRes val anweisung: Int) {
    EMAIL(R.string.template_email, R.string.template_email_instruction),
    STICHPUNKTE(R.string.template_bullets, R.string.template_bullets_instruction),
    ENGLISCH(R.string.template_english, R.string.template_english_instruction),
    KURZFASSUNG(R.string.template_summary, R.string.template_summary_instruction),
}

@Composable
fun OwnModesScreen(
    onUp: () -> Unit,
    /** Opens the editor for the mode with this id, or for a new one (null). */
    onBearbeiten: (String?) -> Unit,
    onAnbieter: () -> Unit,
    viewModel: OwnModesViewModel = hiltViewModel(),
) {
    val zustand by viewModel.zustand.collectAsStateWithLifecycle()
    OwnModesInhalt(
        zustand = zustand,
        onUp = onUp,
        onBearbeiten = onBearbeiten,
        onVorlage = { name, instruction -> viewModel.uebernehmen(name, instruction, danach = onBearbeiten) },
        onAnbieter = onAnbieter,
    )
}

@Composable
fun OwnModesInhalt(
    zustand: OwnModesZustand,
    onUp: () -> Unit,
    onBearbeiten: (String?) -> Unit,
    onVorlage: (String, String) -> Unit,
    onAnbieter: () -> Unit,
) {
    SettingsScaffold(title = { ScreenTitle(stringResource(R.string.modes_title)) }, onUp = onUp) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
        ) {
            item(key = "intro") { Hinweis(stringResource(R.string.modes_intro)) }
            if (!zustand.anbieterEingerichtet) {
                item(key = "provider") {
                    Column {
                        Hinweis(stringResource(R.string.modes_need_provider))
                        TextButton(onClick = onAnbieter, modifier = Modifier.padding(horizontal = 4.dp)) {
                            Text(stringResource(R.string.setup_provider_action))
                        }
                    }
                }
            }
            items(zustand.modi, key = { it.id }) { mode ->
                ListItem(
                    headlineContent = { Text(mode.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(mode.instruction, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.modes_edit),
                    ) { onBearbeiten(mode.id) },
                )
            }
            item(key = "add") {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.modes_add)) },
                    leadingContent = { Icon(KlartextIcons.Plus, contentDescription = null) },
                    modifier = Modifier.clickable(role = Role.Button) { onBearbeiten(null) },
                )
            }
            item(key = "templates") {
                Column {
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                    Text(
                        stringResource(R.string.modes_templates),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
                    )
                    Hinweis(stringResource(R.string.modes_templates_text))
                }
            }
            items(Vorlage.entries, key = { it.name }) { vorlage ->
                val name = stringResource(vorlage.titel)
                val instruction = stringResource(vorlage.anweisung)
                ListItem(
                    headlineContent = { Text(name) },
                    supportingContent = { Text(instruction, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.modes_template_use),
                    ) { onVorlage(name, instruction) },
                )
            }
        }
    }
}

@Composable
private fun Hinweis(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Preview
@Composable
private fun OwnModesVorschau() {
    KlartextTheme {
        OwnModesInhalt(
            OwnModesZustand(laedt = false, modi = listOf(Mode.Custom("a", "Als E-Mail", "Schreib daraus eine E-Mail.")), anbieterEingerichtet = false),
            {}, {}, { _, _ -> }, {},
        )
    }
}
