package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R

/**
 * #154 step 5: up to five label/value rows. At five rows the add button is gone and a hint says why, so a sixth
 * row never exists to send. Save sends the whole list.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun MachineSettingsScreen(
    title: String,
    state: MachineSettingsState,
    actions: SettingsActions,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title.ifEmpty { stringResource(R.string.catalog_settings) }) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    TextButton(onClick = actions.onSave, enabled = state.canSave) {
                        Text(stringResource(R.string.catalog_save))
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.catalog_settings), style = MaterialTheme.typography.titleMedium)
            state.rows.forEach { row ->
                SettingRowFields(row, actions.onChange, actions.onRemove)
            }
            if (state.canAdd) {
                OutlinedButton(onClick = actions.onAdd, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.catalog_settings_add))
                }
            } else {
                Text(stringResource(R.string.catalog_settings_limit), style = MaterialTheme.typography.bodySmall)
            }
            if (state.rows.isNotEmpty() && state.settings == null) {
                Text(
                    stringResource(R.string.catalog_settings_invalid),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            StatusLine(state.status)
        }
    }
}

@Composable
private fun SettingRowFields(
    row: SettingRow,
    onChange: (key: Int, label: String, value: String) -> Unit,
    onRemove: (key: Int) -> Unit,
) {
    val max = MachineSettingsState.TEXT_MAX
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = row.label,
            onValueChange = { onChange(row.key, it.take(max), row.value) },
            label = { Text(stringResource(R.string.catalog_settings_label)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = row.value,
            onValueChange = { onChange(row.key, row.label, it.take(max)) },
            label = { Text(stringResource(R.string.catalog_settings_value)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { onRemove(row.key) }) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.catalog_settings_remove),
            )
        }
    }
}

@Composable
private fun StatusLine(status: SettingsStatus) {
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when (status) {
        is SettingsStatus.Failed ->
            Text(status.failure.text(), live, color = MaterialTheme.colorScheme.error)
        SettingsStatus.Saved -> Text(stringResource(R.string.catalog_settings_saved), live)
        SettingsStatus.Loading, SettingsStatus.Editing, SettingsStatus.Saving -> Unit
    }
}
