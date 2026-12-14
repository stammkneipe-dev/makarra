package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DefaultWatchFlow
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.PlateSettings
import dev.stammkneipe.makarra.model.Plates
import dev.stammkneipe.makarra.model.SetPath
import dev.stammkneipe.makarra.model.WorkoutDraft

/**
 * One exercise of the live workout: its name with the ⋮ menu, and one row per set, warm-ups first as the
 * draft orders them. Superset work sets are labelled `A1`, `B1` by [DefaultWatchFlow.label].
 */
@Composable
internal fun ExerciseCard(
    index: Int,
    draft: WorkoutDraft,
    actions: LiveActions,
    plates: PlateSettings = PlateSettings(),
    onSwap: (LocalId) -> Unit,
) {
    val exercise = draft.exercises[index]
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(HAIRLINE, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(EDGE), verticalArrangement = Arrangement.spacedBy(GAP)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(exercise.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                ExerciseMenu(
                    exercise.name,
                    menuChoices(draft, index),
                    MenuActions(
                        linkNext = { actions.linkWithNext(exercise.id) },
                        unlink = { actions.unlink(exercise.id) },
                        suggestWarmups = { actions.suggestWarmups(exercise.id) },
                        swap = { onSwap(exercise.id) },
                    ),
                )
            }
            exercise.sets.forEachIndexed { setIndex, set ->
                val label = DefaultWatchFlow.label(SetPath(index, setIndex), draft.exercises) ?: setLabel(exercise, set)
                if (set.usesStopwatch) {
                    StopwatchRow(
                        label,
                        set,
                        stopwatchPhase(set, draft.stopwatch),
                        onStart = { actions.startStopwatch(exercise.id, set.id) },
                        onStop = actions::completeStopwatch,
                    )
                } else {
                    RepSetRow(label, set, actions, exercise, plates)
                }
            }
        }
    }
}

/** What the ⋮ menu can do for one exercise; the screen builds it from the draft and the model. */
internal data class MenuActions(
    val linkNext: () -> Unit,
    val unlink: () -> Unit,
    val suggestWarmups: () -> Unit,
    val swap: () -> Unit,
)

/** What the menu of one exercise offers; the screen decides from the draft (issue #158). */
internal data class MenuChoices(
    val canLinkNext: Boolean,
    val inSuperset: Boolean,
    val canSuggestWarmups: Boolean,
    val canSwap: Boolean,
)

/** Link is offered when a next exercise exists and is not already in the same superset; warm-ups for reps. */
internal fun menuChoices(
    draft: WorkoutDraft,
    index: Int,
): MenuChoices {
    val exercise = draft.exercises[index]
    val next = draft.exercises.getOrNull(index + 1)
    val joined = exercise.superset != null && next?.superset == exercise.superset
    val inSuperset = DefaultWatchFlow.blocks(draft.exercises).any { it.size > 1 && index in it }
    return MenuChoices(
        canLinkNext = next != null && !joined,
        inSuperset = inSuperset,
        canSuggestWarmups = exercise.kind == ExerciseKind.Strength && exercise.measure == ExerciseMeasure.Reps,
        canSwap =
            exercise.kind != ExerciseKind.Cardio &&
                exercise.sets.none { it.cardio != null } &&
                exercise.sets.any { !it.done },
    )
}

/** "Satz 2" or "Aufwärmen 1", counted by position inside the warm-ups or the work sets. */
@Composable
private fun setLabel(
    exercise: DraftExercise,
    set: DraftSet,
): String {
    val number = exercise.sets.filter { it.warmup == set.warmup }.indexOfFirst { it.id == set.id } + 1
    return stringResource(if (set.warmup) R.string.training_warmup_label else R.string.training_set_label, number)
}

/** Reps and weight steppers and the done button (issue #155 step 5). A done set is read-only. */
@Composable
private fun RepSetRow(
    label: String,
    set: DraftSet,
    actions: LiveActions,
    exercise: DraftExercise,
    plates: PlateSettings,
) {
    val edit = { reps: Int, weight: Double? -> actions.edit(exercise.id, set.id, reps, weight) }
    // The label sits above the controls: beside them a narrow phone squeezes it to one letter per line.
    Column {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GAP)) {
            Stepper(
                value = stringResource(R.string.training_reps_value, set.reps),
                enabled = !set.done,
                labels = stringResource(R.string.training_reps_minus) to stringResource(R.string.training_reps_plus),
            ) { step -> edit(set.reps + step, set.weightKg) }
            Stepper(
                value = weightText(set.weightKg),
                enabled = !set.done,
                labels =
                    stringResource(R.string.training_weight_minus) to stringResource(R.string.training_weight_plus),
            ) { step -> edit(set.reps, if (step > 0) heavier(set.weightKg) else lighter(set.weightKg)) }
            Spacer(Modifier.weight(1f))
            DoneButton(set.done, label) { actions.toggle(exercise.id, set.id) }
        }
        // The barbell plates follow the stepper live (ADR-029); done sets show nothing.
        val weightKg = set.weightKg
        if (!set.done && exercise.equipment == ExerciseEquipment.Barbell && weightKg != null) {
            PlatesCaption(Plates.perSide(weightKg, plates.barKg, plates.enabledPlatesKg), plates)
        }
    }
}

/** − value +. [labels] are what TalkBack reads for minus and plus; [onStep] gets -1 or +1. */
@Composable
private fun Stepper(
    value: String,
    enabled: Boolean,
    labels: Pair<String, String>,
    onStep: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton("−", labels.first, enabled) { onStep(-1) }
        Text(value, style = MaterialTheme.typography.titleMedium)
        StepButton("+", labels.second, enabled) { onStep(1) }
    }
}

@Composable
private fun StepButton(
    symbol: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier =
            Modifier.sizeIn(minWidth = TOUCH_TARGET, minHeight = TOUCH_TARGET).semantics {
                contentDescription = description
            },
    ) { Text(symbol, style = MaterialTheme.typography.titleMedium) }
}

@Composable
private fun DoneButton(
    done: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    val state = stringResource(if (done) R.string.training_set_done else R.string.training_set_open)
    val description = stringResource(R.string.training_set_toggle, label)
    val modifier =
        Modifier.sizeIn(minWidth = TOUCH_TARGET, minHeight = TOUCH_TARGET).semantics {
            contentDescription = description
            stateDescription = state
        }
    if (done) {
        Button(onClick = onClick, modifier = modifier) { Text("✓") }
    } else {
        FilledTonalButton(onClick = onClick, modifier = modifier) { Text("✓") }
    }
}

@Composable
private fun weightText(weightKg: Double?): String =
    if (weightKg == null) {
        stringResource(R.string.training_bodyweight)
    } else {
        stringResource(R.string.training_kg, kg(weightKg))
    }
