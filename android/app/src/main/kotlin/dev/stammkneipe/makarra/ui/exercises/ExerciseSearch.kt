package dev.stammkneipe.makarra.ui.exercises

import dev.stammkneipe.makarra.model.Exercise

/** #154 step 2: on the device, over [Exercise.displayName], case-insensitive. A blank query keeps every row. */
fun filterExercises(
    exercises: List<Exercise>,
    query: String,
): List<Exercise> {
    val needle = query.trim()
    if (needle.isEmpty()) return exercises
    return exercises.filter { it.displayName.contains(needle, ignoreCase = true) }
}

/** What a picker offers: every exercise except an archived own one. The caller drops bike if it must. */
fun pickable(exercises: List<Exercise>): List<Exercise> = exercises.filter { it.archivedAt == null }
