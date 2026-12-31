package dev.stammkneipe.makarra.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Tier
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashMuted

@Composable
internal fun AccountSettings(
    state: SettingsState,
    actions: SettingsActions,
) {
    Header(R.string.settings_account)
    Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        state.tier?.let { TierRow(it) }
        RedeemForm(actions::redeem)
        state.redeemed?.let { Text(it.label, style = MaterialTheme.typography.bodyMedium) }
        state.strava?.takeIf { it.enabled }?.let { strava ->
            HorizontalDivider()
            StravaSettings(strava.connected, actions)
        }
        HorizontalDivider()
        Column {
            AccountAction(R.string.settings_export, R.drawable.ic_share, actions::export)
            AccountAction(
                R.string.settings_delete,
                R.drawable.ic_delete,
                actions::delete,
                MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun StravaSettings(
    connected: Boolean,
    actions: SettingsActions,
) {
    if (connected) {
        SettingsValue(stringResource(R.string.strava_title), stringResource(R.string.strava_connected))
    } else {
        Text(stringResource(R.string.strava_title), style = MaterialTheme.typography.titleMedium)
    }
    Text(
        stringResource(if (connected) R.string.strava_connected_hint else R.string.strava_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (connected) {
        WideButton(R.string.strava_disconnect, actions::disconnectStrava)
    } else {
        WideButton(R.string.strava_connect, actions::connectStrava)
    }
}

@Composable
private fun AccountAction(
    @StringRes label: Int,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dash.largeTarget)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = Dash.row),
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color)
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium, color = color)
    }
}

@Composable
private fun TierRow(tier: Tier) {
    val label =
        when (tier) {
            Tier.None -> R.string.settings_tier_none
            Tier.Plus -> R.string.settings_tier_plus
            Tier.Premium -> R.string.settings_tier_premium
            Tier.Vip -> R.string.settings_tier_vip
        }
    SettingsValue(stringResource(R.string.settings_tier), stringResource(label))
}

@Composable
private fun RedeemForm(onRedeem: (String) -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    val field: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedTextField(
            code,
            { code = it },
            label = { Text(stringResource(R.string.settings_code)) },
            singleLine = true,
            modifier = modifier,
        )
    }
    val redeem: @Composable () -> Unit = {
        TextButton(
            onClick = { onRedeem(code) },
            enabled = code.isNotBlank(),
            modifier = Modifier.heightIn(min = Dash.touchTarget),
        ) { Text(stringResource(R.string.settings_redeem)) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 280.dp * LocalDensity.current.fontScale) {
            Column(horizontalAlignment = Alignment.End) {
                field(Modifier.fillMaxWidth())
                redeem()
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dash.row),
            ) {
                field(Modifier.weight(1f))
                redeem()
            }
        }
    }
}

/** Available even when the profile and account could not load. */
@Composable
internal fun SignOut(onSignOut: () -> Unit) {
    Column(Modifier.padding(vertical = Dash.pad), verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        WideButton(R.string.settings_sign_out, onSignOut)
        DashMuted(stringResource(R.string.settings_sign_out_hint))
    }
}
