package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.canFinish
import dev.stammkneipe.makarra.model.openSetCount
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.Attempt
import dev.stammkneipe.makarra.ui.exercises.MachineSettingsDeps
import dev.stammkneipe.makarra.ui.exercises.attempt

/** The stored machine settings of one exercise for the line under its name; a failed read shows no line. */

internal fun settingsReader(deps: MachineSettingsDeps): suspend (String) -> List<ExerciseSetting> =
    { id ->
        when (val read = attempt(deps.onUnauthorized) { deps.api.exerciseSettings(id) }) {
            is Attempt.Done -> read.value.settings
            is Attempt.Failed -> emptyList()
        }
    }

/**
 * The top-leading "Trainingsoptionen" menu of iOS `LiveTrainingView` (#317), in its order: "Reihenfolge" with more
 * than one exercise, "Training vorzeitig beenden" while sets are open and a work set is done, the keep-screen-on
 * switch (#373, the setting of Einstellungen → Training), a divider, then "Training verwerfen".
 */
@Composable
internal fun WorkoutOptionsMenu(
    draft: WorkoutDraft,
    enabled: Boolean,
    options: LiveScreenOptions,
    choices: WorkoutOptionChoices,
) {
    val keepScreenOn = options.keepScreenOn
    var open by remember { mutableStateOf(false) }
    val pick = { action: () -> Unit ->
        open = false
        action()
    }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.size(Dash.largeTarget)) {
            Icon(painterResource(R.drawable.ic_more), contentDescription = stringResource(R.string.training_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (draft.exercises.size > 1) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.training_order_title)) },
                    onClick = { pick(choices.order) },
                )
            }
            if (draft.openSetCount > 0 && draft.canFinish) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.training_end_early)) },
                    onClick = { pick(choices.finishEarly) },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.settings_keep_screen_on)) },
                trailingIcon = {
                    Switch(
                        checked = keepScreenOn,
                        onCheckedChange = null,
                        colors =
                            SwitchDefaults.colors(
                                checkedTrackColor = dashColors().kraftFill,
                                checkedThumbColor = Color.White,
                            ),
                    )
                },
                onClick = { pick { options.onKeepScreenOnChange(!keepScreenOn) } },
                modifier =
                    Modifier.semantics {
                        role = Role.Switch
                        toggleableState = ToggleableState(keepScreenOn)
                    },
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = {
                    Text(stringResource(R.string.training_discard_workout), color = MaterialTheme.colorScheme.error)
                },
                onClick = { pick(choices.discard) },
            )
        }
    }
}

/**
 * iOS "Training beenden?" alert: how many sets are still open and that they are not saved. "Beenden" is the
 * confirm button, not where the thumb just tapped in the bar.
 */
@Composable
internal fun FinishDialog(
    openSets: Int,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.training_finish_title)) },
        text = {
            Text(
                if (openSets > 0) {
                    pluralStringResource(R.plurals.training_finish_open, openSets, openSets)
                } else {
                    stringResource(R.string.training_finish_all_done)
                },
            )
        },
        confirmButton = { TextButton(onClick = onFinish) { Text(stringResource(R.string.training_finish)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.training_keep_training)) } },
    )
}
