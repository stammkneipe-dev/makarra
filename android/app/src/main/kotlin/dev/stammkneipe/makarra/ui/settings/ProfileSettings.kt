package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalChoice
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalTitle
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.Stepper
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load

@Composable
internal fun ProfileSettings(
    state: SettingsState,
    actions: SettingsActions,
) {
    JournalPanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            JournalTitle(stringResource(R.string.settings_profile), Modifier.weight(1f))
            Image(
                painterResource(R.drawable.share_plate_mark),
                contentDescription = null,
                modifier = Modifier.size(36.dp),
            )
        }
        when (val profile = state.profile) {
            Load.Loading -> CircularProgressIndicator()
            is Load.Failed -> FailureText(profile.failure)
            is Load.Ready -> ProfileForm(profile.value, state.profileSaved, actions::saveProfile)
        }
    }
}

@Composable
private fun ProfileForm(
    profile: Profile,
    saved: Boolean,
    onSave: (Profile, String, String, Int) -> Unit,
) {
    // Joint and plate saves also replace the profile; only reset a field when its own value changes.
    val savedHeight = profile.heightCm?.toString().orEmpty()
    var name by rememberSaveable(profile.displayName) { mutableStateOf(profile.displayName) }
    var height by rememberSaveable(savedHeight) { mutableStateOf(savedHeight) }
    var target by rememberSaveable(profile.weeklyStrengthTarget) { mutableIntStateOf(profile.weeklyStrengthTarget) }
    val unchanged = name == profile.displayName && height == savedHeight && target == profile.weeklyStrengthTarget
    Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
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
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        ) { Text(stringResource(if (saved && unchanged) R.string.settings_saved else R.string.settings_save)) }
    }
}

@Composable
internal fun JointSettings(
    limited: List<String>,
    onSave: (List<String>) -> Unit,
) {
    var joints by remember(limited) { mutableStateOf(limited) }
    Header(R.string.settings_limitations)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        LimitedJoint.entries.forEach { joint ->
            JournalChoice(stringResource(joint.label), joint.id in joints) { on ->
                joints = if (on) joints + joint.id else joints - joint.id
                onSave(joints)
            }
        }
    }
    Text(
        stringResource(R.string.settings_limitations_hint),
        modifier = Modifier.padding(top = Dash.row),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
