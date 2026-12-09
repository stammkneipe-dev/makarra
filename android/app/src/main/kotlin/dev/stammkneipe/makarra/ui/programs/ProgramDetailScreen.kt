package dev.stammkneipe.makarra.ui.programs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramWorkout
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.WeekdayChips

/**
 * #161: one program, its workouts, and "Plan starten". A built-in program has no save button. The replace
 * dialog shows only for [StartOutcome.NeedsReplace]; only its confirm button sends `replace: true`.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun ProgramDetailScreen(
    state: ProgramDetailState,
    form: StartForm,
    start: StartState,
    actions: ProgramDetailActions,
    onBack: () -> Unit,
) {
    val program = state.program
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (program is Load.Ready) program.value.displayTitle else "") },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (state.editable) {
                        TextButton(
                            onClick = actions::save,
                            enabled = state.canSave,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.programs_save)) }
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (program) {
                Load.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is Load.Failed -> Box(Modifier.padding(16.dp)) { FailureText(program.failure) }
                is Load.Ready -> Body(program.value, state, form, start, actions)
            }
        }
    }
    if (start is StartState.Done && start.outcome is StartOutcome.NeedsReplace) {
        ReplaceDialog(actions::confirmReplace, actions::dismiss)
    }
}

@Composable
private fun Body(
    program: Program,
    state: ProgramDetailState,
    form: StartForm,
    start: StartState,
    actions: ProgramDetailActions,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.failure?.let { FailureText(it) }
        if (state.editable) {
            OutlinedTextField(
                value = state.title,
                onValueChange = actions::title,
                label = { Text(stringResource(R.string.programs_field_title)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.description,
                onValueChange = actions::description,
                label = { Text(stringResource(R.string.programs_field_description)) },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            program.displayDescription?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        }
        Text(
            stringResource(R.string.programs_frequency, program.sessionsPerWeek, program.weeks),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        program.workouts.forEach { WorkoutCard(it) }
        StartSection(form, start, actions)
    }
}

@Composable
private fun WorkoutCard(workout: ProgramWorkout) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(workout.displayTitle, style = MaterialTheme.typography.titleMedium)
            workout.exercises.forEach { exercise ->
                val name = exercise.exerciseDisplayName
                val line = stringResource(R.string.programs_exercise_line, name, exercise.sets, exercise.reps)
                Text(
                    line,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun StartSection(
    form: StartForm,
    start: StartState,
    actions: ProgramDetailActions,
) {
    Text(stringResource(R.string.programs_start_days), style = MaterialTheme.typography.labelLarge)
    WeekdayChips(form.weekdays, actions::toggleDay)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.programs_progressive), Modifier.weight(1f))
        Switch(checked = form.progressive, onCheckedChange = actions::progressive)
    }
    if (start is StartState.Done) {
        when (val outcome = start.outcome) {
            is StartOutcome.Failed -> FailureText(outcome.failure)
            is StartOutcome.Started -> Text(stringResource(R.string.programs_started, outcome.run.title))
            is StartOutcome.NeedsReplace -> Unit
        }
    }
    Button(
        onClick = actions::start,
        enabled = form.canStart && start != StartState.Sending,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(stringResource(R.string.programs_start)) }
}

@Composable
private fun ReplaceDialog(
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.programs_replace_title)) },
        text = { Text(stringResource(R.string.programs_replace_text)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.programs_replace_confirm)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.programs_cancel)) } },
    )
}
