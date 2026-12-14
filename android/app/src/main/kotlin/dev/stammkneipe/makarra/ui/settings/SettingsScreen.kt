package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.model.PlateColorKey
import dev.stammkneipe.makarra.model.PlateSettings
import dev.stammkneipe.makarra.model.Plates
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.Tier
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.training.PlateBar
import dev.stammkneipe.makarra.ui.training.kg
import dev.stammkneipe.makarra.ui.training.plateCanvasColor

/** #165: profile, training, reminder, tier and codes, tokens, export, account deletion. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun SettingsScreen(
    state: SettingsState,
    actions: SettingsActions,
    catalog: @Composable () -> Unit = {},
    health: HealthAccess? = null,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.destination_settings)) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            // Above the list, not in it: a failed delete at the bottom of the list stays visible.
            state.failure?.let { failure ->
                Row(Modifier.padding(horizontal = Dash.edge), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { FailureText(failure) }
                    TextButton(onClick = actions::dismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.planning_ok))
                    }
                }
            }
            SettingsList(state, health, actions, catalog, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SettingsList(
    state: SettingsState,
    health: HealthAccess?,
    actions: SettingsActions,
    catalog: @Composable () -> Unit,
    modifier: Modifier,
) {
    LazyColumn(
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(Dash.edge),
        verticalArrangement = Arrangement.spacedBy(Dash.section),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                Header(R.string.settings_profile)
                when (val profile = state.profile) {
                    Load.Loading -> DashCard { CircularProgressIndicator() }
                    is Load.Failed -> DashCard { FailureText(profile.failure) }
                    is Load.Ready -> DashCard { ProfileForm(profile.value, state.profileSaved, actions::saveProfile) }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                Header(R.string.settings_training)
                DashCard {
                    SwitchRow(
                        R.string.settings_warmups,
                        R.string.settings_warmups_hint,
                        state.suggestWarmups,
                        actions::warmups,
                    )
                    HorizontalDivider(color = dashColors().hairline)
                    SwitchRow(
                        R.string.settings_reminder,
                        R.string.settings_reminder_hint,
                        state.reminder,
                        actions::reminder,
                    )
                    HorizontalDivider(color = dashColors().hairline)
                    HealthRow(health, actions::connectHealth)
                }
            }
        }
        item {
            val profile = state.profile
            if (profile is Load.Ready) {
                Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                    Header(R.string.settings_plates_title)
                    DashCard { PlatesForm(profile.value, state.profileSaved, actions::savePlates) }
                }
            }
        }
        item { catalog() }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                Header(R.string.settings_membership)
                DashCard { TierRow(state.tier) }
                DashCard { RedeemForm(actions::redeem) }
            }
        }
        state.redeemed?.let { item { Text(it.label, style = MaterialTheme.typography.bodyMedium) } }
        tokens(state.tokens, actions)
        item { Header(R.string.settings_account) }
        item { WideButton(R.string.settings_export, actions::export) }
        item {
            OutlinedButton(onClick = actions::delete, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.settings_delete), color = MaterialTheme.colorScheme.error)
            }
        }
        diagnosticsItems(state.diagnostics)
    }
}

@Composable
internal fun Header(title: Int) {
    DashSectionTitle(stringResource(title))
}

@Composable
internal fun WideButton(
    label: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 48.dp)) {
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
        ProminentButton(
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
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(hint)) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

/** #166: one sentence when Health Connect is missing; otherwise the state and the permission sheet. */
@Composable
private fun HealthRow(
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
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(stringResource(R.string.health_title)) },
        supportingContent = hint?.let { { Text(stringResource(it)) } },
        trailingContent =
            button?.let { label ->
                {
                    TextButton(onClick = onConnect, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(label))
                    }
                }
            },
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
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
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
        ProminentButton(
            onClick = { onRedeem(code) },
            enabled = code.isNotBlank(),
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.settings_redeem))
        }
    }
}

/** Bar weight, plates of this gym, and their colors (ADR-029); saved as one profile patch. */
@Composable
private fun PlatesForm(
    profile: Profile,
    saved: Boolean,
    onSave: (PlateSettings) -> Unit,
) {
    var current by androidx.compose.runtime.remember(profile) { mutableStateOf(profile.plateSettings()) }
    val barValue = stringResource(R.string.training_kg, kg(current.barKg))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlateBar(current.enabledPlatesKg, current, height = 36.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.settings_bar_weight),
                Modifier.weight(1f).semantics { stateDescription = barValue },
                style = MaterialTheme.typography.bodyLarge,
            )
            TextButton(
                onClick = { current = current.copy(barKg = PlateBarWeight.step(current.barKg, -1)) },
                enabled = current.barKg > PlateBarWeight.RANGE.start,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.settings_target_less)) }
            Text(kg(current.barKg), style = MaterialTheme.typography.titleMedium)
            TextButton(
                onClick = { current = current.copy(barKg = PlateBarWeight.step(current.barKg, 1)) },
                enabled = current.barKg < PlateBarWeight.RANGE.endInclusive,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.settings_target_more)) }
        }
        HorizontalDivider(color = dashColors().hairline)
        for (plate in Plates.ALL_PLATES) {
            PlateRow(plate, current) { updated -> current = updated }
        }
        TextButton(
            onClick = { current = current.copy(plateColors = emptyMap()) },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.settings_standard_colors)) }
        Text(
            stringResource(R.string.settings_plates_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ProminentButton(
            onClick = { onSave(current) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(if (saved) R.string.settings_saved else R.string.settings_save)) }
    }
}

@Composable
private fun PlateRow(
    plate: Double,
    settings: PlateSettings,
    onChange: (PlateSettings) -> Unit,
) {
    val key = settings.colorKeyFor(plate)
    val colorLabel = stringResource(R.string.settings_plate_color_for, kg(plate), plateColorName(key))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
        Text("${kg(plate)} kg", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        PlateColorChoice(plate, key, colorLabel) { choice ->
            onChange(settings.withColor(plate, choice))
        }
        Switch(
            checked = settings.enabledPlatesKg.contains(plate),
            onCheckedChange = { on ->
                val enabled =
                    if (on) {
                        (settings.enabledPlatesKg + plate).distinct().sortedDescending()
                    } else {
                        settings.enabledPlatesKg.filter { it != plate }
                    }
                onChange(settings.copy(enabledPlatesKg = enabled))
            },
        )
    }
}

@Composable
private fun PlateColorChoice(
    plate: Double,
    selected: PlateColorKey,
    label: String,
    onChoice: (PlateColorKey) -> Unit,
) {
    var open by androidx.compose.runtime.remember { mutableStateOf(false) }
    val dark = isSystemInDarkTheme()
    Box {
        TextButton(
            onClick = { open = true },
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label },
        ) {
            Box(
                Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(plateCanvasColor(selected, dark)),
            )
            Text(plateColorName(selected), Modifier.padding(start = 8.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (choice in PlateColorKey.entries) {
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(plateCanvasColor(choice, dark)),
                            )
                            Text(plateColorName(choice), Modifier.padding(start = 8.dp))
                        }
                    },
                    onClick = {
                        onChoice(choice)
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
private fun plateColorName(key: PlateColorKey): String =
    stringResource(
        when (key) {
            PlateColorKey.Red -> R.string.plate_color_red
            PlateColorKey.Blue -> R.string.plate_color_blue
            PlateColorKey.Yellow -> R.string.plate_color_yellow
            PlateColorKey.Green -> R.string.plate_color_green
            PlateColorKey.White -> R.string.plate_color_white
            PlateColorKey.Black -> R.string.plate_color_black
            PlateColorKey.Silver -> R.string.plate_color_silver
            PlateColorKey.Orange -> R.string.plate_color_orange
            PlateColorKey.Purple -> R.string.plate_color_purple
        },
    )
