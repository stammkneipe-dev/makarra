package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DefaultWatchFlow
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.REST_MAX_SECONDS
import dev.stammkneipe.makarra.model.REST_MIN_SECONDS
import dev.stammkneipe.makarra.model.REST_STEP_SECONDS
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.canMoveExercise
import dev.stammkneipe.makarra.model.restSecondsOf
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.Stepper
import dev.stammkneipe.makarra.ui.exercises.MachineSettingsDeps
import dev.stammkneipe.makarra.ui.exercises.MachineSettingsScreen
import dev.stammkneipe.makarra.ui.exercises.MachineSettingsViewModel
import dev.stammkneipe.makarra.ui.exercises.SettingsActions

/** "Pause ändern": the rest after every open work set of one strength exercise (0…900 s in 15 s steps). */
@Composable
internal fun RestDialog(
    exercise: DraftExercise,
    onSave: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var seconds by remember(exercise.id) { mutableIntStateOf(restSecondsOf(exercise)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(exercise.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                Stepper(
                    stringResource(R.string.training_rest_label) + " " + clock(seconds),
                    stringResource(R.string.training_rest_minus) to stringResource(R.string.training_rest_plus),
                    canDecrease = seconds > REST_MIN_SECONDS,
                    canIncrease = seconds < REST_MAX_SECONDS,
                ) { step ->
                    seconds = (seconds + step * REST_STEP_SECONDS).coerceIn(REST_MIN_SECONDS, REST_MAX_SECONDS)
                }
                Text(
                    stringResource(R.string.training_rest_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(seconds) }, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                Text(stringResource(R.string.training_rest_done))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                Text(stringResource(R.string.training_cancel))
            }
        },
    )
}

/** "Reihenfolge": the workout's exercises with up/down controls; a superset moves as one block. */
@Composable
internal fun OrderDialog(
    draft: WorkoutDraft,
    onMove: (LocalId, ExerciseMove) -> Unit,
    onDismiss: () -> Unit,
) {
    val blocks = DefaultWatchFlow.blocks(draft.exercises)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.training_order_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                ) {
                    draft.exercises.forEachIndexed { index, exercise ->
                        OrderRow(draft, exercise, index, blocks, onMove)
                    }
                }
                Text(
                    stringResource(R.string.training_order_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                Text(stringResource(R.string.training_rest_done))
            }
        },
    )
}

@Composable
private fun OrderRow(
    draft: WorkoutDraft,
    exercise: DraftExercise,
    index: Int,
    blocks: List<List<Int>>,
    onMove: (LocalId, ExerciseMove) -> Unit,
) {
    val block = blocks.firstOrNull { index in it }
    val letter = if (block != null && block.size > 1) ('A' + block.indexOf(index)).toString() else null
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (letter == null) exercise.name else "$letter · ${exercise.name}",
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
        )
        MoveButton(exercise, ExerciseMove.Up, draft, onMove)
        MoveButton(exercise, ExerciseMove.Down, draft, onMove)
    }
}

@Composable
private fun MoveButton(
    exercise: DraftExercise,
    move: ExerciseMove,
    draft: WorkoutDraft,
    onMove: (LocalId, ExerciseMove) -> Unit,
) {
    val label =
        stringResource(
            if (move == ExerciseMove.Up) R.string.training_move_up_label else R.string.training_move_down_label,
            exercise.name,
        )
    IconButton(
        onClick = { onMove(exercise.id, move) },
        enabled = canMoveExercise(draft, exercise.id, move),
        modifier = Modifier.size(Dash.largeTarget),
    ) {
        Icon(painterResource(move.icon()), contentDescription = label)
    }
}

/** "Einstellungen merken": reuses the catalog's machine settings screen over the live API. */
@Composable
internal fun MachineSettingsDialog(
    exercise: DraftExercise,
    deps: MachineSettingsDeps,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val model =
                viewModel(key = "live-machine-settings-${exercise.exerciseId}") {
                    MachineSettingsViewModel(exercise.exerciseId, deps.api, deps.onUnauthorized)
                }
            val state by model.state.collectAsStateWithLifecycle()
            MachineSettingsScreen(
                title = exercise.name,
                state = state,
                actions =
                    SettingsActions(
                        onAdd = { model.add() },
                        onChange = model::change,
                        onRemove = model::remove,
                        onSave = model::save,
                    ),
                onBack = onDismiss,
            )
        }
    }
}
