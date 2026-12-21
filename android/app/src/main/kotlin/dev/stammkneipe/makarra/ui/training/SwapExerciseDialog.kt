package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.MuscleRole
import dev.stammkneipe.makarra.model.canSwapWith
import dev.stammkneipe.makarra.model.isAvailableAt
import dev.stammkneipe.makarra.model.rankedAt
import dev.stammkneipe.makarra.ui.exercises.GymFilterChip
import dev.stammkneipe.makarra.ui.exercises.LocalGymEquipment
import dev.stammkneipe.makarra.ui.exercises.LocalGymScope
import dev.stammkneipe.makarra.ui.exercises.filterExercises
import dev.stammkneipe.makarra.ui.exercises.label

/**
 * Issue #276: "Übung tauschen" lists the server's ranked suggestions for this exercise, the cached
 * catalog filtered by primary muscle when the request fails offline, and the whole catalog while
 * searching. Picking one edits this workout's draft only.
 */
@Composable
internal fun SwapExerciseDialog(
    exercise: DraftExercise,
    onPick: (Exercise) -> Unit,
    onDismiss: () -> Unit,
    loadExercises: suspend () -> List<Exercise>,
    loadSimilar: suspend (String) -> List<Exercise>,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.swap_title)) },
        text = {
            SwapExerciseContent(
                exercise = exercise,
                onPick = onPick,
                loadExercises = loadExercises,
                loadSimilar = loadSimilar,
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.training_cancel)) }
        },
    )
}

/** The sheet's body, apart from the dialog so a Robolectric test can drive it. */
@Composable
internal fun SwapExerciseContent(
    exercise: DraftExercise,
    onPick: (Exercise) -> Unit,
    loadExercises: suspend () -> List<Exercise>,
    loadSimilar: suspend (String) -> List<Exercise>,
) {
    var catalog by remember { mutableStateOf(emptyList<Exercise>()) }
    var suggestions by remember { mutableStateOf<List<Exercise>?>(null) }
    var offline by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val onlyMine = LocalGymScope.current?.onlyMine
    LaunchedEffect(exercise.exerciseId, onlyMine) {
        catalog = loadExercises()
        suggestions =
            runCatching { loadSimilar(exercise.exerciseId) }
                .getOrElse {
                    offline = true
                    emptyList()
                }
    }
    val current = catalog.firstOrNull { it.id == exercise.exerciseId }
    val fallback = remember(catalog, current) { samePrimary(catalog, current) }
    val compatible = catalog.filter { it.archivedAt == null && it.canSwapWith(exercise) }
    val equipment = LocalGymEquipment.current
    val shown =
        (
            if (query.isBlank()) {
                (suggestions ?: fallback).filter { it.canSwapWith(exercise) }
            } else {
                filterExercises(compatible, query)
            }
        ).rankedAt(equipment)
    Column {
        GymFilterChip()
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.swap_search)) },
            singleLine = true,
        )
        if (offline) {
            Text(
                stringResource(R.string.swap_offline),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (shown.isEmpty()) {
            Text(
                stringResource(if (query.isBlank()) R.string.swap_empty else R.string.catalog_empty),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items(shown, key = { it.id }) { candidate -> CandidateRow(candidate, equipment, onPick) }
        }
    }
}

@Composable
private fun CandidateRow(
    candidate: Exercise,
    equipment: List<ExerciseEquipment>?,
    onPick: (Exercise) -> Unit,
) {
    val caption = candidate.caption()
    val unavailable = if (candidate.isAvailableAt(equipment)) null else stringResource(R.string.catalog_unavailable)
    val full = listOfNotNull(caption, unavailable).joinToString(" · ")
    TextButton(
        onClick = { onPick(candidate) },
        modifier = Modifier.semantics { contentDescription = candidate.displayName + ", " + full },
    ) {
        Column {
            Text(candidate.displayName, style = MaterialTheme.typography.bodyLarge)
            Text(full, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Exercise.caption(): String {
    val muscle =
        muscles
            .firstOrNull { it.role == MuscleRole.Primary }
            ?.muscle
            ?.let { stringResource(it.label()) }
            ?: muscleGroup
    val equipment = equipment?.let { stringResource(it.label()) }
    return if (equipment == null) muscle else muscle + " · " + equipment
}

/** The offline rule: same primary muscle and kind, the current exercise left out. */
private fun samePrimary(
    catalog: List<Exercise>,
    current: Exercise?,
): List<Exercise> {
    if (current == null) return emptyList()

    val primary =
        current.muscles
            .filter { it.role == MuscleRole.Primary }
            .map { it.muscle }
            .toSet()

    return catalog.filter { candidate ->
        candidate.id != current.id &&
            candidate.kind == current.kind &&
            candidate.kind != ExerciseKind.Bike &&
            candidate.measure == current.measure &&
            candidate.muscles.any { it.role == MuscleRole.Primary && it.muscle in primary }
    }
}
