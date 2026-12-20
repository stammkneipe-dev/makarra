package dev.stammkneipe.makarra.model
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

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
    /** Plan-editing fields: absent from an older server, so every one has a default and is never sent. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val origin: PlanOrigin? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("started_at") val startedAt: String? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("cancelled_at") val cancelledAt: String? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("edited_at") val editedAt: String? = null,
)

/**
 * The series slot a plan came from, as the plan-editing contract nests it under `origin`. An unknown
 * `kind` from a newer server reads as [Manual], the conservative choice: no series action is offered.
 */
@Serializable(with = PlanOriginSerializer::class)
sealed interface PlanOrigin {
    val originOn: CalendarDate
    val originWeekday: Weekday
    val moved: Boolean

    data class Manual(
        override val originOn: CalendarDate,
        override val originWeekday: Weekday,
        override val moved: Boolean,
    ) : PlanOrigin

    data class Routine(
        val templateId: String,
        override val originOn: CalendarDate,
        override val originWeekday: Weekday,
        override val moved: Boolean,
    ) : PlanOrigin

    data class Program(
        val programRunId: String,
        override val originOn: CalendarDate,
        override val originWeekday: Weekday,
        override val moved: Boolean,
    ) : PlanOrigin
}

@Serializable
private data class PlanOriginFields(
    @SerialName("origin_on") val originOn: CalendarDate,
    @SerialName("origin_weekday") val originWeekday: Weekday,
    val moved: Boolean = false,
    @SerialName("template_id") val templateId: String? = null,
    @SerialName("program_run_id") val programRunId: String? = null,
)

object PlanOriginSerializer : KSerializer<PlanOrigin> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("dev.stammkneipe.makarra.model.PlanOrigin")

    override fun deserialize(decoder: Decoder): PlanOrigin {
        val tagged = decodeTagged(decoder, "kind")
        val fields = tagged.decode(PlanOriginFields.serializer())
        return when (tagged.tag) {
            "program" ->
                fields.programRunId?.let {
                    PlanOrigin.Program(it, fields.originOn, fields.originWeekday, fields.moved)
                }
            "routine" ->
                fields.templateId?.let {
                    PlanOrigin.Routine(it, fields.originOn, fields.originWeekday, fields.moved)
                }
            else -> null
        } ?: PlanOrigin.Manual(fields.originOn, fields.originWeekday, fields.moved)
    }

    override fun serialize(
        encoder: Encoder,
        value: PlanOrigin,
    ) {
        val (tag, fields) =
            when (value) {
                is PlanOrigin.Manual -> "manual" to PlanOriginFields(value.originOn, value.originWeekday, value.moved)
                is PlanOrigin.Routine ->
                    "routine" to
                        PlanOriginFields(
                            value.originOn,
                            value.originWeekday,
                            value.moved,
                            templateId = value.templateId,
                        )
                is PlanOrigin.Program ->
                    "program" to
                        PlanOriginFields(
                            value.originOn,
                            value.originWeekday,
                            value.moved,
                            programRunId = value.programRunId,
                        )
            }
        encodeTagged(encoder, "kind", tag, PlanOriginFields.serializer(), fields)
    }
}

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
