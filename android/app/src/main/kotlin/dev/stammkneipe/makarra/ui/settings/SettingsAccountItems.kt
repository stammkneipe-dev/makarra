package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashMuted

/** "Konto" as on iOS: tier and code, export, delete. The tokens follow in their own section. */
internal fun LazyListScope.accountItems(
    state: SettingsState,
    actions: SettingsActions,
) {
    item(key = SettingsSection.Account.name) {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            Header(R.string.settings_account)
            // iOS Konto has no tier row; a tier the app could not read is left out instead of "Unbekannt".
            state.tier?.let { tier -> DashCard { TierRow(tier) } }
            DashCard { RedeemForm(actions::redeem) }
            state.redeemed?.let { Text(it.label, style = MaterialTheme.typography.bodyMedium) }
            state.strava?.takeIf { it.enabled }?.let { strava ->
                DashCard {
                    Text(stringResource(R.string.strava_title), style = MaterialTheme.typography.titleMedium)
                    if (strava.connected) {
                        Text(
                            stringResource(R.string.strava_connected),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        OutlinedButton(
                            onClick = actions::disconnectStrava,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.strava_disconnect)) }
                    } else {
                        WideButton(R.string.strava_connect, actions::connectStrava)
                    }
                    Text(
                        stringResource(R.string.strava_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            WideButton(R.string.settings_export, actions::export)
            OutlinedButton(onClick = actions::delete, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.settings_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/**
 * "Abmelden", the last section as on iOS (`SettingsView` Abmelden): no confirmation, this device only.
 * It never depends on the account loading, so an offline user can always sign out.
 */
internal fun LazyListScope.signOutItem(onSignOut: () -> Unit) {
    item(key = SettingsSection.SignOut.name) {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
            WideButton(R.string.settings_sign_out, onSignOut)
            DashMuted(stringResource(R.string.settings_sign_out_hint))
        }
    }
}
