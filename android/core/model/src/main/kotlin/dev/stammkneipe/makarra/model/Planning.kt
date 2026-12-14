package dev.stammkneipe.makarra.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PlanSet(
    val id: String,
    @SerialName("set_number") val setNumber: Int,
    val reps: Int,
    @SerialName("weight_kg") val weightKg: Double?,
    @SerialName("rest_seconds") val restSeconds: Int,
    @SerialName("duration_s") val durationS: Int?,
    @SerialName("distance_m") val distanceM: Int?,
    val level: Int?,
    val warmup: Boolean,
)

@Serializable
data class PlanExercise(
    val id: String,
    @SerialName("exercise_id") val exerciseId: String,
    @SerialName("exercise_name") val exerciseName: String,
    @SerialName("exercise_name_de") val exerciseNameDe: String?,
    @SerialName("exercise_display_name") val exerciseDisplayName: String,
    @SerialName("exercise_measure") val exerciseMeasure: ExerciseMeasure = ExerciseMeasure.Reps,
    val position: Int,
    val notes: String?,
    val superset: Int?,
    @SerialName("warmup_sets") val warmupSets: List<PlanSet>,
    val sets: List<PlanSet>,
    /** Barbell drives plate hints (ADR-029).
     *  Null when the snapshot has none or on old servers.
     *  Last, so positional callers keep compiling. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @Serializable(with = UnknownEquipmentAsNull::class)
    @SerialName("exercise_equipment")
    val exerciseEquipment: ExerciseEquipment? = null,
)

@Serializable
data class Plan(
    val id: String,
    @SerialName("client_request_id") val clientRequestId: String?,
    @SerialName("planned_on") val plannedOn: CalendarDate,
    val title: String,
    val notes: String?,
    val status: PlanStatus,
    @SerialName("session_id") val sessionId: String?,
    @Serializable(with = KnownElementsSerializer::class) val exercises: List<PlanExercise>,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("program_run_id") val programRunId: String? = null,
    @SerialName("program_session") val programSession: Int? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("created_by_name") val createdByName: String? = null,
)

@Serializable
data class TemplateSet(
    val id: String,
    @SerialName("set_number") val setNumber: Int,
    val reps: Int,
    @SerialName("weight_kg") val weightKg: Double?,
    @SerialName("rest_seconds") val restSeconds: Int,
    @SerialName("duration_s") val durationS: Int?,
    @SerialName("distance_m") val distanceM: Int?,
    val level: Int?,
    val warmup: Boolean,
)

@Serializable
data class TemplateExercise(
    val id: String,
    @SerialName("exercise_id") val exerciseId: String,
    @SerialName("exercise_name") val exerciseName: String,
    @SerialName("exercise_name_de") val exerciseNameDe: String?,
    @SerialName("exercise_display_name") val exerciseDisplayName: String,
    @SerialName("exercise_measure") val exerciseMeasure: ExerciseMeasure = ExerciseMeasure.Reps,
    val position: Int,
    val notes: String?,
    val superset: Int?,
    @SerialName("warmup_sets") val warmupSets: List<TemplateSet>,
    val sets: List<TemplateSet>,
)

/** ISO weekday: 1 is Monday, 7 is Sunday. */
typealias Weekday = Int

@Serializable
data class Template(
    val id: String,
    @SerialName("client_request_id") val clientRequestId: String?,
    val title: String,
    val notes: String?,
    val weekdays: List<Weekday>,
    val weights: TemplateWeights,
    val paused: Boolean,
    @Serializable(with = KnownElementsSerializer::class) val exercises: List<TemplateExercise>,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)
