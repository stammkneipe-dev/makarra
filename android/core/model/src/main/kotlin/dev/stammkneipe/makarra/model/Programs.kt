package dev.stammkneipe.makarra.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Tagged by `kind`. OpenAPI says unknown kinds may appear: [ProgressionRuleSerializer] reads them as
 * [None] so the program stays readable, like iOS, and never sends a rule it cannot read.
 * Fields are `kotlin.Double`: the nested [Double] would otherwise shadow it.
 */
@Serializable(with = ProgressionRuleSerializer::class)
sealed interface ProgressionRule {
    data object None : ProgressionRule

    @Serializable
    data class Linear(
        @SerialName("increment_kg") val incrementKg: kotlin.Double,
        @SerialName("deload_after") val deloadAfter: Int,
        @SerialName("deload_percent") val deloadPercent: kotlin.Double,
    ) : ProgressionRule

    @Serializable
    data class Double(
        @SerialName("rep_min") val repMin: Int,
        @SerialName("rep_max") val repMax: Int,
        @SerialName("increment_kg") val incrementKg: kotlin.Double,
        @SerialName("deload_after") val deloadAfter: Int,
        @SerialName("deload_percent") val deloadPercent: kotlin.Double,
    ) : ProgressionRule
}

object ProgressionRuleSerializer : KSerializer<ProgressionRule> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("dev.stammkneipe.makarra.model.ProgressionRule")

    override fun deserialize(decoder: Decoder): ProgressionRule {
        val tagged = decodeTagged(decoder, "kind")
        return when (tagged.tag) {
            "linear" -> tagged.decode(ProgressionRule.Linear.serializer())
            "double" -> tagged.decode(ProgressionRule.Double.serializer())
            else -> ProgressionRule.None
        }
    }

    override fun serialize(
        encoder: Encoder,
        value: ProgressionRule,
    ) = when (value) {
        ProgressionRule.None -> encodeTagged(encoder, "kind", "none", NoFields.serializer(), NoFields)
        is ProgressionRule.Linear -> encodeTagged(encoder, "kind", "linear", ProgressionRule.Linear.serializer(), value)
        is ProgressionRule.Double -> encodeTagged(encoder, "kind", "double", ProgressionRule.Double.serializer(), value)
    }

    @Serializable
    private data object NoFields
}

@Serializable
data class ProgramWarmupSet(
    val reps: Int,
    @SerialName("weight_kg") val weightKg: Double?,
    @SerialName("rest_seconds") val restSeconds: Int,
)

@Serializable
data class ProgramExercise(
    val id: String,
    @SerialName("exercise_id") val exerciseId: String,
    @SerialName("exercise_name") val exerciseName: String,
    @SerialName("exercise_name_de") val exerciseNameDe: String?,
    @SerialName("exercise_display_name") val exerciseDisplayName: String,
    val position: Int,
    val sets: Int,
    val reps: Int,
    @SerialName("rest_seconds") val restSeconds: Int,
    @SerialName("duration_s") val durationS: Int?,
    @SerialName("distance_m") val distanceM: Int?,
    val level: Int?,
    val main: Boolean,
    val progression: ProgressionRule,
    @SerialName("warmup_sets") val warmupSets: List<ProgramWarmupSet>,
    val notes: String?,
    val superset: Int?,
)

@Serializable
data class ProgramWorkout(
    val id: String,
    val position: Int,
    val title: String,
    @SerialName("display_title") val displayTitle: String,
    @Serializable(with = KnownElementsSerializer::class) val exercises: List<ProgramExercise>,
    /** Rough length of one session (ADR-037); null from a server before it. */
    @SerialName("estimated_minutes") val estimatedMinutes: Int? = null,
)

@Serializable
data class Program(
    val id: String,
    val builtin: Boolean,
    @SerialName("client_request_id") val clientRequestId: String?,
    val title: String,
    val description: String?,
    val experience: ProgramExperience,
    val equipment: ProgramEquipment,
    @SerialName("sessions_per_week") val sessionsPerWeek: Int,
    val weeks: Int,
    @SerialName("deload_week") val deloadWeek: Int?,
    @SerialName("deload_load_percent") val deloadLoadPercent: Double,
    @SerialName("display_title") val displayTitle: String,
    @SerialName("display_description") val displayDescription: String?,
    @SerialName("next_program_id") val nextProgramId: String?,
    val workouts: List<ProgramWorkout>,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    /** ADR-037: the first one is the section; unknown ids are dropped. Empty from an older server. */
    @Serializable(with = KnownElementsSerializer::class) val categories: List<WorkoutCategory> = emptyList(),
    /** ADR-037: equipment beyond bodyweight; null from an older server, then [WorkoutFit] uses [equipment]. */
    @Serializable(with = RequiredEquipmentSerializer::class) val requires: List<ExerciseEquipment>? = null,
)

@Serializable
data class ProgramRunExercise(
    @SerialName("exercise_id") val exerciseId: String,
    @SerialName("exercise_name") val exerciseName: String,
    @SerialName("exercise_name_de") val exerciseNameDe: String?,
    @SerialName("exercise_display_name") val exerciseDisplayName: String,
    val sets: Int,
    val reps: Int,
    @SerialName("rest_seconds") val restSeconds: Int,
    @SerialName("duration_s") val durationS: Int?,
    @SerialName("distance_m") val distanceM: Int?,
    val level: Int?,
    val main: Boolean,
    val progression: ProgressionRule,
    @SerialName("warmup_sets") val warmupSets: List<ProgramWarmupSet>,
    @SerialName("start_weight_kg") val startWeightKg: Double?,
    @SerialName("weight_kg") val weightKg: Double?,
    @SerialName("last_lifted_kg") val lastLiftedKg: Double?,
    @SerialName("fail_streak") val failStreak: Int,
)

@Serializable
data class NextProgramWorkout(
    val number: Int,
    val week: Int,
    @SerialName("workout_title") val workoutTitle: String,
    val deload: Boolean,
    @SerialName("plan_id") val planId: String?,
    @SerialName("planned_on") val plannedOn: CalendarDate?,
)

@Serializable
data class ProgramLiftResult(
    @SerialName("exercise_id") val exerciseId: String,
    @SerialName("exercise_name") val exerciseName: String,
    @SerialName("exercise_name_de") val exerciseNameDe: String?,
    @SerialName("exercise_display_name") val exerciseDisplayName: String,
    @SerialName("start_weight_kg") val startWeightKg: Double?,
    @SerialName("last_lifted_kg") val lastLiftedKg: Double?,
    @SerialName("gained_kg") val gainedKg: Double?,
)

@Serializable
data class ProgramSummary(
    @SerialName("sessions_done") val sessionsDone: Int,
    @SerialName("volume_kg") val volumeKg: Double,
    val lifts: List<ProgramLiftResult>,
)

@Serializable
data class RunWorkout(
    val title: String,
    @SerialName("exercise_ids") val exerciseIds: List<String>,
    val supersets: List<Int?>,
)

@Serializable
data class ProgramRun(
    val id: String,
    @SerialName("client_request_id") val clientRequestId: String?,
    @SerialName("program_id") val programId: String?,
    val title: String,
    val status: ProgramRunStatus,
    val weekdays: List<Weekday>,
    val progressive: Boolean,
    @SerialName("sessions_per_week") val sessionsPerWeek: Int,
    val weeks: Int,
    @SerialName("deload_week") val deloadWeek: Int?,
    @SerialName("sessions_done") val sessionsDone: Int,
    @SerialName("sessions_total") val sessionsTotal: Int,
    @SerialName("started_on") val startedOn: CalendarDate,
    @SerialName("finished_on") val finishedOn: CalendarDate?,
    val next: NextProgramWorkout?,
    val workouts: List<RunWorkout>,
    @Serializable(with = KnownElementsSerializer::class) val exercises: List<ProgramRunExercise>,
    val summary: ProgramSummary?,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)
