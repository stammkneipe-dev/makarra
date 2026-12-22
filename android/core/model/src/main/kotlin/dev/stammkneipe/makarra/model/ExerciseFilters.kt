package dev.stammkneipe.makarra.model

/**
 * Catalog filters shared by the list, pickers and swaps (#363, #436): OR inside a category, AND
 * across categories. [equipment] holds the chosen equipment; [ExerciseEquipment.Bodyweight] is
 * "Ohne Geräte" and matches only rows whose server summary carries explicit `equipment_free = true`.
 * Missing, unknown or old cached rows never pass and no exercise ids are hardcoded.
 */
data class ExerciseFilters(
    val equipment: Set<ExerciseEquipment> = emptySet(),
    val muscles: Set<Muscle> = emptySet(),
) {
    val isEmpty: Boolean
        get() = equipment.isEmpty() && muscles.isEmpty()

    fun matches(exercise: Exercise): Boolean = matchesEquipment(exercise) && matchesMuscle(exercise)

    private fun matchesEquipment(exercise: Exercise): Boolean =
        equipment.isEmpty() ||
            equipment.any { selected ->
                if (selected == EquipmentFree) {
                    exercise.equipmentFree == true
                } else {
                    exercise.equipment == selected
                }
            }

    companion object {
        /** The "Ohne Geräte" filter option; it reads [Exercise.equipmentFree], never the coarse field. */
        val EquipmentFree: ExerciseEquipment = ExerciseEquipment.Bodyweight
    }

    private fun matchesMuscle(exercise: Exercise): Boolean =
        muscles.isEmpty() ||
            muscles.any { muscle ->
                exercise.muscles.any { it.muscle == muscle } || exercise.muscleGroup == muscle.wire
            }
}

fun List<Exercise>.filteredBy(filters: ExerciseFilters): List<Exercise> =
    when {
        filters.isEmpty -> this
        else -> filter(filters::matches)
    }

/** True when the loaded rows carry the server's optional `equipment_free` answer at all. */
val List<Exercise>.hasEquipmentFreeData: Boolean
    get() = any { it.equipmentFree != null }

fun ExerciseFilters.toggleEquipment(equipment: ExerciseEquipment): ExerciseFilters =
    copy(equipment = if (equipment in this.equipment) this.equipment - equipment else this.equipment + equipment)

fun ExerciseFilters.toggleMuscle(muscle: Muscle): ExerciseFilters =
    copy(muscles = if (muscle in muscles) muscles - muscle else muscles + muscle)

/** The home shortcut: a temporary equipment filter to bodyweight only, toggled off when already set. */
fun ExerciseFilters.toggleHome(): ExerciseFilters {
    val home = setOf(ExerciseFilters.EquipmentFree)
    return copy(equipment = if (equipment == home) emptySet() else home)
}
