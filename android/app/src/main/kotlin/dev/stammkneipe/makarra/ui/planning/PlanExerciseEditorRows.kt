package dev.stammkneipe.makarra.ui.planning
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.Stepper
import dev.stammkneipe.makarra.ui.training.kg

/**
 * One exercise of a plan draft: name, order, remove, and the steppers for sets, reps or seconds,
 * weight, and rest. The same row plans a new unit and edits one before it starts.
 */
@Composable
internal fun PlanExerciseEditRow(
    index: Int,
    exercise: TemplateExercise,
    count: Int,
    onEdit: ((PlanDraft) -> PlanDraft) -> Unit,
) {
    val name = exercise.exerciseDisplayName
    val first = exercise.sets.firstOrNull()
    DashCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (index > 0) {
                IconButton(onClick = { onEdit { it.move(index, -1) } }) {
                    Icon(painterResource(R.drawable.ic_move_up), stringResource(R.string.training_move_up_label, name))
                }
            }
            if (index < count - 1) {
                IconButton(onClick = { onEdit { it.move(index, 1) } }) {
                    Icon(
                        painterResource(R.drawable.ic_move_down),
                        stringResource(R.string.training_move_down_label, name),
                    )
                }
            }
            IconButton(onClick = { onEdit { it.remove(index) } }) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.planning_remove_exercise, name))
            }
        }
        val sets = pluralStringResource(R.plurals.planning_plan_set_count, exercise.sets.size, exercise.sets.size)
        StepRow(sets, name) { delta -> onEdit { it.sets(index, delta) } }
        val seconds = first?.durationS
        val target =
            if (seconds != null) {
                stringResource(R.string.planning_seconds, seconds)
            } else {
                pluralStringResource(R.plurals.planning_plan_rep_count, first?.reps ?: 0, first?.reps ?: 0)
            }
        StepRow(target, name) { delta -> onEdit { it.target(index, delta) } }
        if (seconds == null) {
            val weight =
                first?.weightKg?.let { "${kg(it, currentLocale())} kg" }
                    ?: stringResource(R.string.planning_bodyweight)
            StepRow(weight, name) { delta -> onEdit { it.weight(index, delta) } }
        }
        val rest = first?.restSeconds ?: 0
        StepRow(stringResource(R.string.planning_rest, "$rest s"), name) { delta -> onEdit { it.rest(index, delta) } }
    }
}

@Composable
internal fun StepRow(
    value: String,
    exercise: String,
    onStep: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Stepper(
            value,
            stringResource(R.string.planning_less, value, exercise) to
                stringResource(R.string.planning_more, value, exercise),
            onStep = onStep,
        )
    }
}
