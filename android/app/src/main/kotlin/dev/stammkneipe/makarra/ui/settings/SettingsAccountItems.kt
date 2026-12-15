package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R

/** Account header, export, delete, and the diagnostics at the very end of the settings list. */
internal fun LazyListScope.accountItems(
    state: SettingsState,
    actions: SettingsActions,
) {
    item { Header(R.string.settings_account) }
    item { WideButton(R.string.settings_export, actions::export) }
    item {
        OutlinedButton(onClick = actions::delete, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.settings_delete), color = MaterialTheme.colorScheme.error)
        }
    }
    diagnosticsItems(state.diagnostics)
}
