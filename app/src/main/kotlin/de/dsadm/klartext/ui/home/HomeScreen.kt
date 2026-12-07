package de.dsadm.klartext.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.dsadm.klartext.R
import de.dsadm.klartext.designsystem.Wordmark

/** One row on the overview: title plus its current value. */
data class HomeRow(val key: String, val title: String, val summary: String, val onClick: () -> Unit)

@Composable
fun HomeInhalt(rows: List<HomeRow>, contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    LazyColumn(modifier = modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "header") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 24.dp)) {
                Wordmark()
                Text(
                    stringResource(R.string.claim),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        items(rows.size, key = { rows[it].key }) { index ->
            val row = rows[index]
            ListItem(
                headlineContent = { Text(row.title) },
                supportingContent = { Text(row.summary) },
                modifier = Modifier.clickable(role = Role.Button, onClick = row.onClick),
            )
        }
    }
}
