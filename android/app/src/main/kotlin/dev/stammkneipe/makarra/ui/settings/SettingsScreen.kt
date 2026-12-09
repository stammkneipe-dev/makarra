package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiTokenInfo
import dev.stammkneipe.makarra.model.ApiTokenKind
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.Tier
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load

/** #165: profile, training, reminder, tier and codes, tokens, export, account deletion. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun SettingsScreen(
    state: SettingsState,
    actions: SettingsActions,
    catalog: @Composable () -> Unit = {},
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.destination_settings)) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.failure?.let { failure ->
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { FailureText(failure) }
                        TextButton(onClick = actions::dismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.planning_ok))
                        }
                    }
                }
            }
            item { Header(R.string.settings_profile) }
            when (val profile = state.profile) {
                Load.Loading -> item { CircularProgressIndicator() }
                is Load.Failed -> item { FailureText(profile.failure) }
                is Load.Ready -> item { ProfileForm(profile.value, state.profileSaved, actions::saveProfile) }
            }
            item { Header(R.string.settings_training) }
            item {
                val hint = R.string.settings_warmups_hint
                SwitchRow(R.string.settings_warmups, hint, state.suggestWarmups, actions::warmups)
            }
            item {
                val hint = R.string.settings_reminder_hint
                SwitchRow(R.string.settings_reminder, hint, state.reminder, actions::reminder)
            }
            item { catalog() }
            item { Header(R.string.settings_membership) }
            item { TierRow(state.tier) }
            item { RedeemForm(actions::redeem) }
            state.redeemed?.let { item { Text(it.label, style = MaterialTheme.typography.bodyMedium) } }
            tokens(state.tokens, actions)
            item { Header(R.string.settings_account) }
            item { WideButton(R.string.settings_export, actions::export) }
            item {
                OutlinedButton(onClick = actions::delete, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.settings_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun Header(title: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun WideButton(
    label: Int,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(label))
    }
}

@Composable
private fun ProfileForm(
    profile: Profile,
    saved: Boolean,
    onSave: (Profile, String, String, Int) -> Unit,
) {
    var name by rememberSaveable(profile) { mutableStateOf(profile.displayName) }
    var height by rememberSaveable(profile) { mutableStateOf(profile.heightCm?.toString().orEmpty()) }
    var target by rememberSaveable(profile) { mutableIntStateOf(profile.weeklyStrengthTarget) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            name,
            { name = it },
            label = { Text(stringResource(R.string.settings_display_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            height,
            { height = it.filter(Char::isDigit) },
            label = { Text(stringResource(R.string.settings_height)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        TargetStepper(target) { target = it }
        Button(
            onClick = { onSave(profile, name, height, target) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(if (saved) R.string.settings_saved else R.string.settings_save)) }
    }
}

@Composable
private fun TargetStepper(
    target: Int,
    onChange: (Int) -> Unit,
) {
    val value = stringResource(R.string.settings_target_value, target)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.settings_target),
            Modifier.weight(1f).semantics { stateDescription = value },
            style = MaterialTheme.typography.bodyLarge,
        )
        TextButton(
            onClick = { onChange(WeeklyTarget.step(target, -1)) },
            enabled = target > WeeklyTarget.RANGE.first,
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.settings_target_less)) }
        Text(target.toString(), style = MaterialTheme.typography.titleMedium)
        TextButton(
            onClick = { onChange(WeeklyTarget.step(target, 1)) },
            enabled = target < WeeklyTarget.RANGE.last,
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.settings_target_more)) }
    }
}

@Composable
private fun SwitchRow(
    title: Int,
    hint: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(hint)) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

@Composable
private fun TierRow(tier: Tier?) {
    val label =
        when (tier) {
            null -> R.string.settings_tier_unknown
            Tier.None -> R.string.settings_tier_none
            Tier.Plus -> R.string.settings_tier_plus
            Tier.Premium -> R.string.settings_tier_premium
            Tier.Vip -> R.string.settings_tier_vip
        }
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_tier)) },
        trailingContent = { Text(stringResource(label)) },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

@Composable
private fun RedeemForm(onRedeem: (String) -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            code,
            { code = it },
            label = { Text(stringResource(R.string.settings_code)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Button(onClick = { onRedeem(code) }, enabled = code.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.settings_redeem))
        }
    }
}

private fun LazyListScope.tokens(
    tokens: Load<List<ApiTokenInfo>>,
    actions: SettingsActions,
) {
    item { Header(R.string.settings_tokens) }
    when (tokens) {
        Load.Loading -> item { CircularProgressIndicator() }
        is Load.Failed -> item { FailureText(tokens.failure) }
        is Load.Ready -> {
            if (tokens.value.isEmpty()) item { Text(stringResource(R.string.settings_tokens_none)) }
            items(tokens.value, key = ApiTokenInfo::id) { TokenRow(it, actions::revoke) }
        }
    }
    item { WideButton(R.string.settings_token_create, actions::createToken) }
}

@OptIn(ExperimentalMaterial3Api::class) // SwipeToDismissBox is still experimental in Material 3.
@Composable
private fun TokenRow(
    token: ApiTokenInfo,
    onRevoke: (String) -> Unit,
) {
    val swipe = rememberSwipeToDismissBoxState()
    val revoke = stringResource(R.string.settings_token_revoke, token.name)
    SwipeToDismissBox(
        state = swipe,
        backgroundContent = {},
        enableDismissFromStartToEnd = false,
        onDismiss = { value -> if (value == SwipeToDismissBoxValue.EndToStart) onRevoke(token.id) },
    ) {
        ListItem(
            headlineContent = { Text(token.name) },
            supportingContent = {
                Text(
                    stringResource(
                        when (token.kind) {
                            ApiTokenKind.Talos -> R.string.settings_token_kind_stk
                            ApiTokenKind.Legacy -> R.string.settings_token_kind_ft
                        },
                    ) + " · " + token.createdAt.take(DATE_LENGTH),
                )
            },
            // The swipe has a button twin, so TalkBack and keyboard users can revoke too.
            trailingContent = {
                IconButton(onClick = { onRevoke(token.id) }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = revoke)
                }
            },
            modifier = Modifier.heightIn(min = 48.dp),
        )
    }
}

/** `2026-12-08T10:00:00Z` shows as `2026-12-08`. */
private const val DATE_LENGTH = 10
