package dev.stammkneipe.makarra.ui.exercises

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.dashColors

/** Save sends the whole list. Keep the keys stable when a row above the focused field is removed. */
@Composable
fun MachineSettingsScreen(
    title: String,
    state: MachineSettingsState,
    actions: SettingsActions,
    onBack: () -> Unit,
) {
    CatalogForm(stringResource(R.string.destination_settings), onBack, state.canSave, actions.onSave) {
        JournalPanel {
            val settings = stringResource(R.string.catalog_settings)
            CatalogHeading(title.ifBlank { settings }) {
                if (title.isNotBlank()) {
                    Text(
                        settings,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        when (val status = state.status) {
            is SettingsStatus.Failed -> CatalogMessage(status.failure.text(), error = true)
            SettingsStatus.Saved -> CatalogMessage(stringResource(R.string.catalog_settings_saved), error = false)
            SettingsStatus.Loading -> CatalogLoading()
            SettingsStatus.Editing, SettingsStatus.Saving -> Unit
        }
        if (state.status != SettingsStatus.Loading) {
            state.rows.forEachIndexed { index, row ->
                key(row.key) {
                    SettingRowFields(row, index + 1, actions)
                }
            }
            if (state.canAdd) {
                TextButton(onClick = actions.onAdd, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                    Text(stringResource(R.string.catalog_settings_add), Modifier.padding(start = Dash.row))
                }
            } else {
                Text(
                    stringResource(R.string.catalog_settings_limit),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.rows.isNotEmpty() && state.settings == null) {
                CatalogMessage(stringResource(R.string.catalog_settings_invalid), error = true)
            }
        }
    }
}

@Composable
private fun SettingRowFields(
    row: SettingRow,
    number: Int,
    actions: SettingsActions,
) {
    val label = @Composable { modifier: Modifier ->
        SettingField(row.label, R.string.catalog_settings_label, modifier) {
            actions.onChange(row.key, it, row.value)
        }
    }
    val value = @Composable { modifier: Modifier ->
        SettingField(row.value, R.string.catalog_settings_value, modifier) {
            actions.onChange(row.key, row.label, it)
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        BoxWithConstraints(Modifier.weight(1f)) {
            if (maxWidth < MIN_PAIR_WIDTH || LocalDensity.current.fontScale >= LARGE_CATALOG_TEXT) {
                Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
                    label(Modifier.fillMaxWidth())
                    value(Modifier.fillMaxWidth())
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
                    label(Modifier.weight(1f))
                    value(Modifier.weight(1f))
                }
            }
        }
        IconButton(onClick = { actions.onRemove(row.key) }, modifier = Modifier.size(Dash.touchTarget)) {
            val target = row.label.ifBlank { number.toString() }
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = "${stringResource(R.string.catalog_settings_remove)} · $target",
            )
        }
    }
    HorizontalDivider(color = dashColors().hairline)
}

private val MIN_PAIR_WIDTH = 264.dp

@Composable
private fun SettingField(
    text: String,
    @StringRes label: Int,
    modifier: Modifier,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = text,
        onValueChange = { onChange(it.take(MachineSettingsState.TEXT_MAX)) },
        label = { Text(stringResource(label)) },
        singleLine = true,
        shape = Dash.controlRadius,
        textStyle =
            MaterialTheme.typography.bodyLarge.copy(
                fontFeatureSettings = "tnum",
                textDirection = TextDirection.Content,
            ),
        modifier = modifier,
    )
}
