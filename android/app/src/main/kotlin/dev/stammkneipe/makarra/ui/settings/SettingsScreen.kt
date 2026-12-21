package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.Tier
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.Stepper
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load

/** #165: profile, training, plates, gyms, reminder, Health, account, tokens, diagnostics, sign-out. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun SettingsScreen(
    state: SettingsState,
    actions: SettingsActions,
    entries: SettingsEntries = SettingsEntries(),
    services: SettingsServices = SettingsServices(),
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
            SettingsList(state, services, actions, entries, Modifier.weight(1f))
        }
    }
}

/**
 * The section order of iOS `SettingsView` (#136): athlete settings first, then reminder and Health,
 * Konto and the Coach-Bot tokens, diagnostics, the intro, and Abmelden last. The catalog row sits in
 * Training where iOS lists "Eigene Übungen".
 */
@Composable
private fun SettingsList(
    state: SettingsState,
    services: SettingsServices,
    actions: SettingsActions,
    entries: SettingsEntries,
    modifier: Modifier,
) {
    LazyColumn(
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(Dash.edge),
        verticalArrangement = Arrangement.spacedBy(Dash.section),
    ) {
        item(key = SettingsSection.Profile.name) {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                Header(R.string.settings_profile)
                when (val profile = state.profile) {
                    Load.Loading -> DashCard { CircularProgressIndicator() }
                    is Load.Failed -> DashCard { FailureText(profile.failure) }
                    is Load.Ready ->
                        DashCard {
                            ProfileForm(
                                profile.value,
                                state.profileSaved,
                                actions::saveProfile,
                                actions::saveLimitations,
                            )
                        }
                }
            }
        }
        item(key = SettingsSection.Training.name) {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                Header(R.string.settings_training)
                DashCard { TrainingSettings(state, actions, entries.catalog) }
            }
        }
        item(key = SettingsSection.Equipment.name) { entries.equipment() }
        item(key = SettingsSection.Plates.name) { PlatesSettingsItem(state, actions) }
        services.gyms?.let { store ->
            item(key = SettingsSection.Gyms.name) { GymsSection(store, entries.onOpenStudio) }
        }
        item(key = SettingsSection.Reminder.name) {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                Header(R.string.settings_reminder_title)
                DashCard { ReminderSetting(state, actions) }
            }
        }
        item(key = SettingsSection.Health.name) {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                Header(R.string.health_title)
                DashCard { HealthRow(services.health, actions::connectHealth) }
            }
        }
        accountItems(state, actions)
        tokens(state.tokens, actions)
        diagnosticsItems(state.diagnostics)
        item(key = SettingsSection.Intro.name) { entries.onboarding() }
        item {
            dev.stammkneipe.makarra.ui.ai
                .AiEntry()
        }
        signOutItem(actions::signOut)
    }
}

/** The settings sections top to bottom, as iOS `SettingsView` lists them. Keys of the list items. */
internal enum class SettingsSection {
    Profile,
    Training,
    Equipment,
    Plates,
    Gyms,
    Reminder,
    Health,
    Account,
    Tokens,
    Diagnostics,
    Intro,
    SignOut,
}

/** Rows other features own: the #212 catalog in Training and the onboarding replay before Abmelden. */
class SettingsEntries(
    val catalog: @Composable () -> Unit = {},
    val onboarding: @Composable () -> Unit = {},
    val onOpenStudio: () -> Unit = {},
    /** "Meine Ausstattung" (ADR-037), device only. */
    val equipment: @Composable () -> Unit = {},
)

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
    onSaveJoints: (List<String>) -> Unit,
) {
    var name by rememberSaveable(profile) { mutableStateOf(profile.displayName) }
    var height by rememberSaveable(profile) { mutableStateOf(profile.heightCm?.toString().orEmpty()) }
    var target by rememberSaveable(profile) { mutableIntStateOf(profile.weeklyStrengthTarget) }
    var joints by remember(profile) { mutableStateOf(profile.limitedJoints) }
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
        Text(
            stringResource(R.string.settings_limitations),
            style = MaterialTheme.typography.titleSmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LimitedJoint.entries.forEach { joint ->
                FilterChip(
                    selected = joint.id in joints,
                    onClick = {
                        joints = if (joint.id in joints) joints - joint.id else joints + joint.id
                        onSaveJoints(joints)
                    },
                    label = { Text(stringResource(joint.label)) },
                )
            }
        }
        Text(
            stringResource(R.string.settings_limitations_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
    FlowRow(
        Modifier.fillMaxWidth(),
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        Text(
            stringResource(R.string.settings_target),
            Modifier.semantics { stateDescription = value },
            style = MaterialTheme.typography.bodyLarge,
        )
        Stepper(
            target.toString(),
            stringResource(R.string.settings_target_less) to stringResource(R.string.settings_target_more),
            canDecrease = target > WeeklyTarget.RANGE.first,
            canIncrease = target < WeeklyTarget.RANGE.last,
        ) { step -> onChange(WeeklyTarget.step(target, step)) }
    }
}

@Composable
internal fun TierRow(tier: Tier) {
    val label =
        when (tier) {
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
internal fun RedeemForm(onRedeem: (String) -> Unit) {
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
