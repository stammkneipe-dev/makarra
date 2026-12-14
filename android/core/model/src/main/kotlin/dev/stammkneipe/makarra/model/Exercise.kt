package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ExerciseMuscle(
    val muscle: Muscle,
    val role: MuscleRole,
)

@Serializable
data class ExerciseSetting(
    val label: String,
    val value: String,
)

@Serializable
data class ExerciseSettings(
    @SerialName("exercise_id") val exerciseId: String,
    val settings: List<ExerciseSetting>,
    @SerialName("updated_at") val updatedAt: String?,
)

/**
 * One catalog or own exercise as `GET /api/exercises` returns it.
 * [muscleGroup] stays a string: the server may add values.
 * [displayName] and [displayInstructions] follow `locale` / `Accept-Language`.
 * [measure] is [ExerciseMeasure.Reps] when an old server leaves it out.
 */
@Serializable
data class Exercise(
    val id: String,
    @SerialName("user_id") val userId: String?,
    val name: String,
    @SerialName("muscle_group") val muscleGroup: String,
    val kind: ExerciseKind,
    @SerialName("video_url") val videoUrl: String?,
    @SerialName("name_de") val nameDe: String?,
    val instructions: List<String>,
    @SerialName("instructions_de") val instructionsDe: List<String>,
    @SerialName("display_name") val displayName: String,
    @SerialName("display_instructions") val displayInstructions: List<String>,
    @SerialName("image_count") val imageCount: Int,
    @SerialName("created_at") val createdAt: String,
    @Serializable(with = KnownElementsSerializer::class) val muscles: List<ExerciseMuscle>,
    @Serializable(with = UnknownEquipmentAsNull::class) val equipment: ExerciseEquipment?,
    val notes: String?,
    @SerialName("archived_at") val archivedAt: String?,
    val measure: ExerciseMeasure = ExerciseMeasure.Reps,
) {
    val isOwn: Boolean
        get() = userId != null

    fun imageUrl(index: Int): String = "https://images.makarra.stammkneipe.dev/$id/$index.jpg"
}

/**
 * `GET /api/exercises/{id}/similar` (issue #276). Each suggestion carries the exercise plus its
 * rank fields (`shared_secondary`, `last_used_on`); the server already ordered them, and
 * [MakarraJson] ignores the extras here.
 */
@Serializable
data class ExerciseSuggestions(
    val suggestions: List<Exercise>,
)

/**
 * The kind of an own exercise the app creates. Strength needs its primary muscle (ADR-011) and counts reps
 * or time (ADR-016); cardio has neither. Bike stays out: a bike exercise is a workout of its own.
 */
sealed interface OwnExerciseKind {
    data class Strength(
        val primary: Muscle,
        val measure: ExerciseMeasure,
    ) : OwnExerciseKind

    data object Cardio : OwnExerciseKind
}

/** The fields of `POST /api/exercises` and the details of `PATCH /api/exercises/{id}`. */
data class OwnExerciseWrite(
    val name: String,
    val kind: OwnExerciseKind,
    val equipment: ExerciseEquipment?,
    val notes: String?,
)

/** `PATCH /api/exercises/{id}`. The kind cannot change, so [Details] sends no `kind`. */
sealed interface ExercisePatch {
    data class Details(
        val write: OwnExerciseWrite,
    ) : ExercisePatch

    data class Archived(
        val archived: Boolean,
    ) : ExercisePatch
}
