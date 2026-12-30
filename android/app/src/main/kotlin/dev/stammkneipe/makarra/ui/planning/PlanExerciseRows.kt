package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanExercise
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.training.kg

private const val STACK_PLAN_TEXT = 1.4f

/** A plan's exercises as rows: name, localized sets summary, and the how-to info button (iOS parity). */
@Composable
internal fun PlanExerciseRows(
    plan: Plan,
    onInfo: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        plan.exercises.sortedBy { it.position }.forEach { exercise ->
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PlanExerciseLine(exercise.exerciseDisplayName, planSetsSummary(exercise)) { onInfo(exercise.exerciseId) }
        }
    }
}

@Composable
internal fun PlanExerciseLine(
    name: String,
    summary: String,
    onInfo: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val type = MaterialTheme.typography
        val figures = type.bodyMedium.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.Medium)
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant
        if (LocalDensity.current.fontScale >= STACK_PLAN_TEXT) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                Text(name, style = type.titleSmall)
                if (summary.isNotEmpty()) Text(summary, style = figures, color = secondary)
            }
        } else {
            Text(name, Modifier.weight(1f), style = type.bodyLarge, fontWeight = FontWeight.Medium)
            if (summary.isNotEmpty()) {
                Text(
                    summary,
                    Modifier.weight(1f).padding(start = Dash.row),
                    style = figures,
                    textAlign = TextAlign.End,
                    color = secondary,
                )
            }
        }
        IconButton(
            onClick = onInfo,
            modifier = Modifier.size(Dash.touchTarget),
        ) {
            Icon(
                painterResource(R.drawable.ic_info),
                contentDescription = stringResource(R.string.training_info_label, name),
                tint = secondary,
                modifier = Modifier.size(Dash.edge),
            )
        }
    }
}

/** "3 × 8 · 60 kg" when every work set matches, otherwise just the set count (iOS `setsSummary`). */
@Composable
internal fun planSetsSummary(exercise: PlanExercise): String {
    val sets = exercise.sets
    val first = sets.firstOrNull() ?: return ""
    val count = sets.size
    return when {
        exercise.exerciseMeasure == ExerciseMeasure.Time -> timedSummary(sets, first, count)
        first.durationS != null -> cardioPlanSummary(sets, first, count)
        else -> strengthSummary(sets, first, count)
    }
}

@Composable
private fun timedSummary(
    sets: List<dev.stammkneipe.makarra.model.PlanSet>,
    first: dev.stammkneipe.makarra.model.PlanSet,
    count: Int,
): String {
    val same = sets.all { it.durationS == first.durationS && it.weightKg == first.weightKg }
    val seconds = first.durationS
    return if (same && seconds != null) {
        times(count.toString(), holdSummary(seconds, first.weightKg))
    } else {
        countText(count, R.string.planning_set_one, R.string.planning_sets)
    }
}

@Composable
private fun cardioPlanSummary(
    sets: List<dev.stammkneipe.makarra.model.PlanSet>,
    first: dev.stammkneipe.makarra.model.PlanSet,
    count: Int,
): String {
    val durationS = first.durationS
    val same = sets.all { it.durationS == durationS && it.level == first.level && it.distanceM == first.distanceM }
    if (!same || durationS == null) {
        return countText(count, R.string.planning_interval_one, R.string.planning_interval_count)
    }
    val interval = cardioSummary(durationS, first.level, first.distanceM)
    return if (count == 1) interval else times(count.toString(), interval)
}

@Composable
private fun strengthSummary(
    sets: List<dev.stammkneipe.makarra.model.PlanSet>,
    first: dev.stammkneipe.makarra.model.PlanSet,
    count: Int,
): String {
    val sameReps = sets.all { it.reps == first.reps }
    val sameWeight = sets.all { it.weightKg == first.weightKg }
    val parts =
        buildList {
            add(
                if (sameReps) {
                    times(count.toString(), first.reps.toString())
                } else {
                    countText(count, R.string.planning_set_one, R.string.planning_sets)
                },
            )
            if (sameWeight) {
                first.weightKg?.let { add(stringResource(R.string.planning_kg, kg(it, currentLocale()))) }
            }
        }
    return parts.joinToString(" · ")
}

@Composable
private fun times(
    count: String,
    value: String,
): String = stringResource(R.string.planning_times, count, value)

@Composable
private fun countText(
    count: Int,
    one: Int,
    many: Int,
): String = if (count == 1) stringResource(one) else stringResource(many, count)

@Composable
private fun holdSummary(
    seconds: Int,
    weightKg: Double?,
): String {
    val duration = holdDurationText(seconds)
    return if (weightKg != null && weightKg > 0) {
        duration + " · " + stringResource(R.string.planning_kg, kg(weightKg, currentLocale()))
    } else {
        duration
    }
}

@Composable
private fun cardioSummary(
    durationS: Int,
    level: Int?,
    distanceM: Int?,
): String {
    val parts = mutableListOf(cardioDurationText(durationS))
    level?.let { parts += stringResource(R.string.training_cardio_level, it) }
    distanceM?.let { meters ->
        parts +=
            if (meters < METERS_PER_KILOMETER) {
                stringResource(R.string.training_cardio_distance, meters)
            } else {
                stringResource(R.string.planning_distance_km, kilometersText(meters, currentLocale()))
            }
    }
    return parts.joinToString(" · ")
}
