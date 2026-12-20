package dev.stammkneipe.makarra.model

/** `gym=active` when a gym is active and the user has not turned the filter off; otherwise omit it. */
fun gymScope(
    hasActiveGym: Boolean,
    onlyMine: Boolean = true,
): String? = if (hasActiveGym && onlyMine) "active" else null

/** Allow and deny lists of one gym. An exercise is never in both: the Worker rejects that with 400. */
data class ExerciseRules(
    val allow: List<String>,
    val deny: List<String>,
) {
    fun allow(id: String): ExerciseRules = ExerciseRules((allow + id).distinct(), deny.filterNot { it == id })

    fun deny(id: String): ExerciseRules = ExerciseRules(allow.filterNot { it == id }, (deny + id).distinct())

    fun remove(id: String): ExerciseRules = ExerciseRules(allow.filterNot { it == id }, deny.filterNot { it == id })
}
