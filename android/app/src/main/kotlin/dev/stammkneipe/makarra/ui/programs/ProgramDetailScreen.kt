package dev.stammkneipe.makarra.ui.programs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramEquipment
import dev.stammkneipe.makarra.model.ProgramWorkout
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.ExerciseInfoHost
import dev.stammkneipe.makarra.ui.exercises.rememberExerciseInfoController
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanCaption
import dev.stammkneipe.makarra.ui.planning.PlanEditorBar
import dev.stammkneipe.makarra.ui.planning.PlanExerciseLine
import dev.stammkneipe.makarra.ui.planning.PlanHeading
import dev.stammkneipe.makarra.ui.planning.PlanMasthead
import dev.stammkneipe.makarra.ui.planning.PlanSave
import dev.stammkneipe.makarra.ui.planning.PlanTitleField
import dev.stammkneipe.makarra.ui.planning.WeekdayChips
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.weekdayShort

/**
 * #161: one program, its workouts, and "Plan starten". A built-in program has no save button. The replace
 * dialog shows only for [StartOutcome.NeedsReplace]; only its confirm button sends `replace: true`.
 */
@Composable
fun ProgramDetailScreen(
    state: ProgramDetailState,
    view: StartView,
    actions: ProgramDetailActions,
    onBack: () -> Unit,
    loadExercise: suspend (String) -> Exercise? = { null },
) {
    val start = view.start
    val program = state.program
    val info = rememberExerciseInfoController(loadExercise)
    Scaffold(
        topBar = {
            PlanEditorBar(stringResource(R.string.programs_section), { BackButton(onBack) }) {
                if (state.editable) {
                    PlanSave(state.canSave, actions::save, stringResource(R.string.programs_save))
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (program) {
                Load.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is Load.Failed -> Box(Modifier.padding(16.dp)) { FailureText(program.failure) }
                is Load.Ready -> Body(program.value, state, view, actions, info::show)
            }
        }
    }
    if (start is StartState.Done && start.outcome is StartOutcome.NeedsReplace) {
        ReplaceDialog(actions::confirmReplace, actions::dismiss)
    }
    ExerciseInfoHost(info)
}

@Composable
private fun Body(
    program: Program,
    state: ProgramDetailState,
    view: StartView,
    actions: ProgramDetailActions,
    onInfo: (String) -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dash.edge, vertical = Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.pad),
    ) {
        state.failure?.let { FailureText(it) }
        val frequency = stringResource(R.string.programs_frequency, program.sessionsPerWeek, program.weeks)
        if (state.editable) {
            PlanTitleField(state.title, actions::title, stringResource(R.string.programs_field_title))
            OutlinedTextField(
                value = state.description,
                onValueChange = actions::description,
                label = { Text(stringResource(R.string.programs_field_description)) },
                modifier = Modifier.fillMaxWidth(),
            )
            PlanCaption(frequency)
        } else {
            ProgramOverview(program, frequency)
        }
        program.deloadWeek?.let { week ->
            Text(
                stringResource(R.string.programs_deload_week, week, program.deloadLoadPercent.toInt()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        program.workouts.forEach { WorkoutCard(it, onInfo) }
        StartSection(program, view, actions)
    }
}

@Composable
internal fun ProgramOverview(
    program: Program,
    frequency: String,
) {
    JournalPanel {
        PlanMasthead {
            PlanHeading(program.displayTitle)
            PlanCaption(frequency)
        }
        program.displayDescription?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
        }
    }
}

@Composable
private fun WorkoutCard(
    workout: ProgramWorkout,
    onInfo: (String) -> Unit,
) {
    DashCard {
        Text(
            workout.displayTitle,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        workout.exercises.forEach { exercise ->
            HorizontalDivider(color = dashColors().hairline)
            PlanExerciseLine(
                exercise.exerciseDisplayName,
                stringResource(R.string.planning_times, exercise.sets.toString(), exercise.reps.toString()),
            ) { onInfo(exercise.exerciseId) }
        }
    }
}

data class StartView(
    val form: StartForm,
    val overlaps: List<RoutineOverlap>,
    val start: StartState,
)

@Composable
private fun StartSection(
    program: Program,
    view: StartView,
    actions: ProgramDetailActions,
) {
    val form = view.form
    val start = view.start
    DashSectionTitle(stringResource(R.string.programs_start_days))
    WeekdayChips(form.weekdays, actions::toggleDay)
    SwitchRow(stringResource(R.string.programs_progressive), form.progressive, actions::progressive)
    StartWeights(form.weights, program.equipment == ProgramEquipment.Dumbbells, actions)
    RoutineOverlaps(view.overlaps, form.pausesRoutines, actions)
    if (start is StartState.Done) {
        when (val outcome = start.outcome) {
            is StartOutcome.Failed -> FailureText(outcome.failure)
            is StartOutcome.Started -> {
                Text(
                    stringResource(R.string.programs_started, outcome.run.title),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleMedium,
                )
                outcome.unpaused.forEach { routine ->
                    Text(
                        stringResource(R.string.programs_routine_not_paused, routine.title),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            is StartOutcome.NeedsReplace -> Unit
        }
    }
    ProminentButton(
        onClick = actions::start,
        enabled = form.canStart && start != StartState.Sending,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(stringResource(R.string.programs_start)) }
}

/** One field per main exercise; blank lets the server take the last session's heaviest set. */
@Composable
private fun StartWeights(
    weights: List<WeightField>,
    perDumbbell: Boolean,
    actions: ProgramDetailActions,
) {
    if (weights.isEmpty()) return
    Text(
        stringResource(R.string.programs_start_weights),
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    Text(
        stringResource(
            if (perDumbbell) R.string.programs_start_weights_dumbbell else R.string.programs_start_weights_hint,
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    weights.forEach { field ->
        val bad = field.input == StartWeightInput.Bad
        OutlinedTextField(
            value = field.text,
            onValueChange = { actions.weight(field.exerciseId, it) },
            label = { Text(stringResource(R.string.programs_weight_field, field.name)) },
            supportingText = if (bad) ({ Text(stringResource(R.string.programs_weight_invalid)) }) else null,
            isError = bad,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** "Deine Routine „Beine" plant auch: Mo, Do." with the pause switch, off by default, like iOS. */
@Composable
private fun RoutineOverlaps(
    overlaps: List<RoutineOverlap>,
    pauses: Boolean,
    actions: ProgramDetailActions,
) {
    if (overlaps.isEmpty()) return
    val locale = currentLocale()
    overlaps.forEach { overlap ->
        val days = overlap.days.joinToString(", ") { weekdayShort(it, locale) }
        Text(
            stringResource(R.string.programs_routine_overlap, overlap.routine.title, days),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SwitchRow(stringResource(R.string.programs_pause_routines), pauses, actions::pausesRoutines)
    Text(
        stringResource(R.string.programs_pause_routines_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
