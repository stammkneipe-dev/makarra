package dev.stammkneipe.makarra.ui.training

import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseFilters
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMode
import dev.stammkneipe.makarra.model.MuscleRole
import dev.stammkneipe.makarra.model.canSwapWith
import dev.stammkneipe.makarra.model.exerciseMode
import dev.stammkneipe.makarra.model.filteredBy
import dev.stammkneipe.makarra.model.rankedAt
import dev.stammkneipe.makarra.ui.exercises.filterExercises

/** The candidate list of the swap sheet before and after explicit filters (#276, #363, #436). */
internal class SwapCatalog(
    private val offered: List<Exercise>,
    private val similar: List<Exercise>,
    private val exercise: DraftExercise,
) {
    fun shown(
        query: String,
        filters: ExerciseFilters,
        equipment: List<ExerciseEquipment>?,
        addNew: ((Exercise) -> Unit)?,
    ): List<Exercise> {
        val base =
            if (query.isBlank()) {
                similar.filter { it.canSwapWith(exercise) }
            } else {
                searchResults(offered, exercise, query, addNew)
            }
        return base.filteredBy(filters).rankedAt(equipment)
    }
}

/**
 * Explicit search reaches the whole catalog, not just the similar suggestions. Incompatible hits
 * stay visible when they can be added as a new exercise, after the compatible ones.
 */
private fun searchResults(
    offered: List<Exercise>,
    exercise: DraftExercise,
    query: String,
    addNew: ((Exercise) -> Unit)?,
): List<Exercise> {
    val matches = filterExercises(offered, query).filter { it.exerciseMode() != ExerciseMode.Bike }
    val swappable = matches.filter { it.canSwapWith(exercise) }
    val addable = if (addNew == null) emptyList() else matches.filter { !it.canSwapWith(exercise) }
    return swappable + addable
}

/** The offline rule: same primary muscle and kind, the current exercise left out. */
internal fun samePrimary(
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
