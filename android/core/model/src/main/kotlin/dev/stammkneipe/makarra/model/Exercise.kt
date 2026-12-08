package dev.stammkneipe.makarra.model

data class ExerciseMuscle(
    val muscle: Muscle,
    val role: MuscleRole,
)

data class ExerciseSetting(
    val label: String,
    val value: String,
)

data class ExerciseSettings(
    val exerciseId: String,
    val settings: List<ExerciseSetting>,
    val updatedAt: String?,
)

/**
 * One catalog or own exercise as `GET /api/exercises` returns it.
 * [muscleGroup] stays a string: the server may add values.
 * [displayName] and [displayInstructions] follow `locale` / `Accept-Language`.
 */
data class Exercise(
    val id: String,
    val userId: String?,
    val name: String,
    val muscleGroup: String,
    val kind: ExerciseKind,
    val videoUrl: String?,
    val nameDe: String?,
    val instructions: List<String>,
    val instructionsDe: List<String>,
    val displayName: String,
    val displayInstructions: List<String>,
    val imageCount: Int,
    val createdAt: String,
    val muscles: List<ExerciseMuscle>,
    val equipment: ExerciseEquipment?,
    val notes: String?,
    val archivedAt: String?,
    val measure: ExerciseMeasure,
) {
    val isOwn: Boolean
        get() = userId != null

    fun imageUrl(index: Int): String = "https://images.makarra.stammkneipe.dev/$id/$index.jpg"
}
