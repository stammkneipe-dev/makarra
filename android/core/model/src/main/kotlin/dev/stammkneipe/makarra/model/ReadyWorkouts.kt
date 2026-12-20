package dev.stammkneipe.makarra.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * The closed category set of ADR-037. Apps own labels and order; a list decodes through
 * [KnownElementsSerializer], so an id this app does not know is skipped.
 */
@Serializable
enum class WorkoutCategory {
    @SerialName("gym")
    Gym,

    @SerialName("dumbbells")
    Dumbbells,

    @SerialName("home")
    Home,

    @SerialName("full_body")
    FullBody,

    @SerialName("upper_body")
    UpperBody,

    @SerialName("lower_body")
    LowerBody,

    @SerialName("core")
    Core,

    @SerialName("mobility")
    Mobility,
}

/** One exercise of a [ReadyWorkout]: uniform sets; [durationS] is the hold of a time exercise. */
@Serializable
data class ReadyWorkoutExercise(
    val id: String,
    @SerialName("exercise_id") val exerciseId: String,
    @SerialName("exercise_display_name") val exerciseDisplayName: String,
    val sets: Int,
    val reps: Int,
    @SerialName("rest_seconds") val restSeconds: Int,
    @SerialName("duration_s") val durationS: Int?,
)

/** `GET /api/ready-workouts`: a built-in single workout, started as a normal plan (ADR-037). */
@Serializable
data class ReadyWorkout(
    val id: String,
    @SerialName("display_title") val displayTitle: String,
    @SerialName("display_description") val displayDescription: String?,
    @Serializable(with = KnownElementsSerializer::class) val categories: List<WorkoutCategory>,
    @Serializable(with = RequiredEquipmentSerializer::class) val requires: List<ExerciseEquipment>,
    @SerialName("estimated_minutes") val estimatedMinutes: Int,
    @Serializable(with = KnownElementsSerializer::class) val exercises: List<ReadyWorkoutExercise>,
)

/** `POST /api/ready-workouts/{id}/plan`. A retry reuses [clientRequestId]. */
@Serializable
data class ReadyWorkoutPlan(
    @SerialName("planned_on") val plannedOn: CalendarDate,
    @SerialName("client_request_id") val clientRequestId: String,
)

/**
 * `requires` with every element kept: an equipment id this app does not know becomes
 * [ExerciseEquipment.Other], so the filter never shows an item it cannot vouch for.
 */
object RequiredEquipmentSerializer : KSerializer<List<ExerciseEquipment>> by ListSerializer(UnknownEquipmentAsOther)

private object UnknownEquipmentAsOther : KSerializer<ExerciseEquipment> {
    private val known = ExerciseEquipment.serializer()

    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("dev.stammkneipe.makarra.model.RequiredEquipment", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): ExerciseEquipment {
        val index = known.descriptor.getElementIndex(decoder.decodeString())
        return if (index == CompositeDecoder.UNKNOWN_NAME) ExerciseEquipment.Other else ExerciseEquipment.entries[index]
    }

    override fun serialize(
        encoder: Encoder,
        value: ExerciseEquipment,
    ) = known.serialize(encoder, value)
}

/**
 * The equipment filter of ADR-037: an item fits when everything it requires is available; bodyweight
 * always is. A program from an older server has no `requires`; its `equipment` tag stands in.
 */
object WorkoutFit {
    fun fits(
        requires: List<ExerciseEquipment>,
        available: Set<ExerciseEquipment>,
    ): Boolean = requires.all { it == ExerciseEquipment.Bodyweight || it in available }

    fun requires(program: Program): List<ExerciseEquipment> =
        program.requires
            ?: when (program.equipment) {
                ProgramEquipment.Gym -> listOf(ExerciseEquipment.Barbell, ExerciseEquipment.Machine)
                ProgramEquipment.Dumbbells -> listOf(ExerciseEquipment.Dumbbell, ExerciseEquipment.Kettlebell)
                ProgramEquipment.Home -> emptyList()
            }

    /** The section of a program: its first known category, else its `equipment` tag. */
    fun section(program: Program): WorkoutCategory =
        program.categories.firstOrNull()
            ?: when (program.equipment) {
                ProgramEquipment.Gym -> WorkoutCategory.Gym
                ProgramEquipment.Dumbbells -> WorkoutCategory.Dumbbells
                ProgramEquipment.Home -> WorkoutCategory.Home
            }
}
