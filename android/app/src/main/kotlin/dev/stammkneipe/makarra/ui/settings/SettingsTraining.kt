package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors

/**
 * Training settings in iOS order: warm-up sets, the exercise catalog (where iOS lists "Eigene Übungen"),
 * then keep-screen-on (#373).
 */
@Composable
internal fun TrainingSettings(
    state: SettingsState,
    actions: SettingsActions,
    catalog: @Composable () -> Unit,
) {
    SwitchRow(
        R.string.settings_warmups,
        R.string.settings_warmups_hint,
        state.suggestWarmups,
        actions::warmups,
    )
    HorizontalDivider(color = dashColors().hairline)
    catalog()
    HorizontalDivider(color = dashColors().hairline)
    SwitchRow(
        R.string.settings_keep_screen_on,
        R.string.settings_keep_screen_on_hint,
        state.keepScreenOn,
        actions::keepScreenOn,
    )
}

/** "Erinnerung", its own section after the gyms as on iOS `ReminderSection`. */
@Composable
internal fun ReminderSetting(
    state: SettingsState,
    actions: SettingsActions,
) {
    SwitchRow(
        R.string.settings_reminder,
        R.string.settings_reminder_hint,
        state.reminder,
        actions::reminder,
    )
}

@Composable
private fun SwitchRow(
    title: Int,
    hint: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dash.touchTarget)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = Dash.gap),
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** #166: one sentence when Health Connect is missing; otherwise the state and the permission sheet. */
@Composable
internal fun HealthRow(
    access: HealthAccess?,
    onConnect: () -> Unit,
) {
    val hint =
        when (access) {
            null -> null
            HealthAccess.Unavailable -> R.string.health_unavailable
            HealthAccess.NotGranted -> R.string.health_not_connected
            is HealthAccess.Granted -> R.string.health_connected
        }
    val button =
        when (access) {
            HealthAccess.NotGranted -> R.string.health_connect
            is HealthAccess.Granted -> R.string.health_manage
            HealthAccess.Unavailable, null -> null
        }
    if (hint == null) {
        CircularProgressIndicator()
        return
    }
    Text(
        stringResource(hint),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (button != null) {
        WideButton(button, onConnect, Modifier.padding(top = Dash.gap))
    }
}
