package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.ui.Dash

@Composable
internal fun ExerciseCardHeader(
    exercise: DraftExercise,
    groupIndex: Int,
    choices: MenuChoices,
    actions: LiveActions,
    handlers: ExerciseListHandlers,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.padding(start = Dash.unit), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = Dash.gap)) {
            Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                Text(exercise.name, style = MaterialTheme.typography.titleLarge)
                if (choices.inSuperset) {
                    Text(
                        stringResource(R.string.training_superset, groupIndex + 1),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.tertiary,
                    )
                }
            }
            // iOS MachineSettingsLine: "Sitz 4 · Polster 2" under the name, a tap opens the editor.
            handlers.settingsLine?.takeIf { !choices.isCardio }?.let { read ->
                MachineSettingsLine(exercise.exerciseId, handlers.settingsVersion, read) {
                    handlers.settings(exercise.id)
                }
            }
        }
        IconButton(
            onClick = { handlers.info(exercise.exerciseId) },
            modifier = Modifier.size(Dash.touchTarget),
        ) {
            Icon(
                painterResource(R.drawable.ic_info),
                contentDescription = stringResource(R.string.training_info_label, exercise.name),
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(Dash.edge),
            )
        }
        ExerciseMenu(
            exercise.name,
            choices,
            MenuActions(
                linkNext = { actions.linkWithNext(exercise.id) },
                unlink = { actions.unlink(exercise.id) },
                suggestWarmups = { actions.suggestWarmups(exercise.id) },
                swap = { handlers.swap(exercise.id) },
                addWorkSet = { actions.addWorkSet(exercise.id) },
                addWarmupSet = { actions.addWarmupSet(exercise.id) },
                changeRest = { handlers.rest(exercise.id) },
                rememberSettings = { handlers.settings(exercise.id) },
                move = { move -> actions.moveExercise(exercise.id, move) },
            ),
        )
    }
}

/** The stored settings as one line, or nothing while none are stored or they cannot be read. */
@Composable
private fun MachineSettingsLine(
    exerciseId: String,
    version: Int,
    read: suspend (String) -> List<ExerciseSetting>,
    onEdit: () -> Unit,
) {
    val settings by produceState(emptyList<ExerciseSetting>(), exerciseId, version) { value = read(exerciseId) }
    if (settings.isEmpty()) return
    val spoken =
        stringResource(R.string.training_settings_spoken, settings.joinToString(", ") { "${it.label} ${it.value}" })
    val edit = stringResource(R.string.catalog_edit)
    Text(
        settings.joinToString(" · ") { "${it.label} ${it.value}" },
        Modifier
            .heightIn(min = TOUCH_TARGET)
            .clickable(onClickLabel = edit, role = Role.Button, onClick = onEdit)
            .wrapContentHeight(Alignment.CenterVertically)
            .semantics { contentDescription = spoken },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
