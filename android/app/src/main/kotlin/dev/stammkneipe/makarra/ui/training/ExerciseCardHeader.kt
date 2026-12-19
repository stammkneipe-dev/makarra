package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DraftExercise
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
    Row(Modifier.padding(start = Dash.pad), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = Dash.row).semantics(mergeDescendants = true) { heading() }) {
            if (choices.inSuperset) {
                Text(
                    stringResource(R.string.training_superset, groupIndex + 1),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.tertiary,
                )
            }
            Text(exercise.name, style = MaterialTheme.typography.titleMedium)
        }
        IconButton(
            onClick = { handlers.info(exercise.exerciseId) },
            modifier = Modifier.size(Dash.largeTarget),
        ) {
            Icon(
                painterResource(R.drawable.ic_info),
                contentDescription = stringResource(R.string.training_info_label, exercise.name),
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
