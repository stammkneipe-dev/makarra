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

/**
 * What `GET /api/plan-editing` promises. A server without the route answers 404 and the app keeps its
 * old actions; every flag defaults to false so a partial answer hides only what it does not name.
 * [weekScope] means the series preview/apply body accepts `week_start`: one week only, no source change.
 */
@Serializable
data class PlanEditing(
    val version: Int = 1,
    val start: Boolean = false,
    val cancel: Boolean = false,
    val move: Boolean = false,
    @SerialName("edit_exercises") val editExercises: Boolean = false,
    @SerialName("series_preview") val seriesPreview: Boolean = false,
    @SerialName("series_apply") val seriesApply: Boolean = false,
    val revision: String? = null,
    @SerialName("week_scope") val weekScope: Boolean = false,
)

/** The series a preview or apply changes: one routine or the running program. */
@Serializable(with = SeriesSourceSerializer::class)
sealed interface SeriesSource {
    data class Routine(
        val templateId: String,
    ) : SeriesSource

    data class Program(
        val programRunId: String,
    ) : SeriesSource
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
private data class SeriesSourceFields(
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("template_id") val templateId: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("program_run_id") val programRunId: String? = null,
)

object SeriesSourceSerializer : KSerializer<SeriesSource> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("dev.stammkneipe.makarra.model.SeriesSource")

    override fun deserialize(decoder: Decoder): SeriesSource {
        val tagged = decodeTagged(decoder, "kind")
        val fields = tagged.decode(SeriesSourceFields.serializer())
        return when (tagged.tag) {
            "program" -> SeriesSource.Program(fields.programRunId.orEmpty())
            else -> SeriesSource.Routine(fields.templateId.orEmpty())
        }
    }

    override fun serialize(
        encoder: Encoder,
        value: SeriesSource,
    ) {
        when (value) {
            is SeriesSource.Routine ->
                encodeTagged(
                    encoder,
                    "kind",
                    "routine",
                    SeriesSourceFields.serializer(),
                    SeriesSourceFields(templateId = value.templateId),
                )
            is SeriesSource.Program ->
                encodeTagged(
                    encoder,
                    "kind",
                    "program",
                    SeriesSourceFields.serializer(),
                    SeriesSourceFields(programRunId = value.programRunId),
                )
        }
    }
}

/** What a preview or apply changes: the series' weekdays, or one unit's exercises. */
@Serializable(with = SeriesChangeSerializer::class)
sealed interface SeriesChange {
    data class Weekdays(
        val weekdays: List<Weekday>,
    ) : SeriesChange

    data class Exercises(
        val planId: String,
        val exercises: List<SeriesExercise>,
    ) : SeriesChange
}

/**
 * One exercise of a series change in the create shape `POST /api/plans` uses: no ids, only the
 * targets. The response echoes it, so the same type reads and writes it.
 */
@Serializable
data class SeriesExercise(
    @SerialName("exercise_id") val exerciseId: String,
    val notes: String? = null,
    val superset: Int? = null,
    @SerialName("warmup_sets") val warmupSets: List<SeriesSet> = emptyList(),
    val sets: List<SeriesSet> = emptyList(),
)

@Serializable
data class SeriesSet(
    val reps: Int,
    @SerialName("weight_kg") val weightKg: Double? = null,
    @SerialName("rest_seconds") val restSeconds: Int? = null,
    @SerialName("duration_s") val durationS: Int? = null,
    @SerialName("distance_m") val distanceM: Int? = null,
    val level: Int? = null,
    val warmup: Boolean = false,
)

/** The editor's template rows in the series create shape. */
fun TemplateExercise.asSeriesExercise(): SeriesExercise =
    SeriesExercise(
        exerciseId = exerciseId,
        notes = notes,
        superset = superset,
        warmupSets = warmupSets.map { it.asSeriesSet() },
        sets = sets.map { it.asSeriesSet() },
    )

private fun TemplateSet.asSeriesSet(): SeriesSet =
    SeriesSet(
        reps = reps,
        weightKg = weightKg,
        restSeconds = restSeconds,
        durationS = durationS,
        distanceM = distanceM,
        level = level,
        warmup = warmup,
    )

@OptIn(ExperimentalSerializationApi::class)
@Serializable
private data class SeriesChangeFields(
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val weekdays: List<Weekday>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("plan_id") val planId: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val exercises: List<SeriesExercise>? = null,
)

object SeriesChangeSerializer : KSerializer<SeriesChange> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("dev.stammkneipe.makarra.model.SeriesChange")

    override fun deserialize(decoder: Decoder): SeriesChange {
        val tagged = decodeTagged(decoder, "kind")
        val fields = tagged.decode(SeriesChangeFields.serializer())
        return when (tagged.tag) {
            "exercises" ->
                SeriesChange.Exercises(
                    planId = fields.planId.orEmpty(),
                    exercises = fields.exercises.orEmpty(),
                )
            else -> SeriesChange.Weekdays(fields.weekdays.orEmpty())
        }
    }

    override fun serialize(
        encoder: Encoder,
        value: SeriesChange,
    ) {
        when (value) {
            is SeriesChange.Weekdays ->
                encodeTagged(
                    encoder,
                    "kind",
                    "weekdays",
                    SeriesChangeFields.serializer(),
                    SeriesChangeFields(weekdays = value.weekdays),
                )
            is SeriesChange.Exercises ->
                encodeTagged(
                    encoder,
                    "kind",
                    "exercises",
                    SeriesChangeFields.serializer(),
                    SeriesChangeFields(planId = value.planId, exercises = value.exercises),
                )
        }
    }
}

/**
 * The read-only preview body. [weekStart] is the Monday of one week: present means only that week
 * changes, no weekdays or exercises of the source; absent means the permanent change.
 */
@Serializable
data class PlanSeriesPreviewRequest(
    val source: SeriesSource,
    val change: SeriesChange,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("week_start") val weekStart: CalendarDate? = null,
    /** Units the user explicitly leaves out for a one-time frequency reduction; skipped, not moved. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("skip_plan_ids") val skipPlanIds: List<String> = emptyList(),
)

/** The preview body plus the revision it was shown under; the server refuses another revision. */
data class PlanSeriesApplyRequest(
    val preview: PlanSeriesPreviewRequest,
    val revision: String,
)

/** One affected unit of a preview: what happens to it, where it goes, and why it is kept. */
@Serializable
data class SeriesEntry(
    @SerialName("plan_id") val planId: String,
    val action: String,
    val reason: String? = null,
    @SerialName("from_on") val fromOn: CalendarDate,
    @SerialName("to_on") val toOn: CalendarDate,
    @SerialName("from_weekday") val fromWeekday: Weekday,
    @SerialName("to_weekday") val toWeekday: Weekday,
    val title: String = "",
    @SerialName("program_session") val programSession: Int? = null,
) {
    val moves: Boolean get() = action == "move" || action == "edit"

    /** An explicit frequency reduction: the unit is skipped, not moved. */
    val skips: Boolean get() = action == "skip"
}

/** A collision the preview found: two units of the series on one day, or a day already held. */
@Serializable
data class SeriesConflict(
    @SerialName("plan_id") val planId: String,
    val reason: String,
    @SerialName("target_on") val targetOn: CalendarDate,
    @SerialName("occupied_by") val occupiedBy: String? = null,
)

/** A unit the apply would add on a day the series does not cover yet. */
@Serializable
data class SeriesCreate(
    @SerialName("planned_on") val plannedOn: CalendarDate,
    @SerialName("origin_weekday") val originWeekday: Weekday,
    val title: String = "",
    @SerialName("program_session") val programSession: Int? = null,
)

/** The counts over a preview's lists. */
@Serializable
data class SeriesSummary(
    val move: Int = 0,
    val edit: Int = 0,
    val skip: Int = 0,
    val keep: Int = 0,
    val create: Int = 0,
    val conflicts: Int = 0,
)

/** The source of a preview as the server names it; the two documented shapes both decode. */
@Serializable
data class SeriesSourceInfo(
    val kind: String = "",
    val id: String? = null,
    @SerialName("template_id") val templateId: String? = null,
    @SerialName("program_run_id") val programRunId: String? = null,
    val title: String = "",
) {
    val targetId: String? get() = id ?: templateId ?: programRunId
}

/** `POST /api/plan-series/preview`: entries, creations, conflicts, and the revision to apply. */
@Serializable
data class SeriesPreview(
    val source: SeriesSourceInfo,
    val change: SeriesChange,
    val revision: String,
    val today: CalendarDate,
    @SerialName("week_start") val weekStart: CalendarDate? = null,
    @SerialName("skip_plan_ids") val skipPlanIds: List<String> = emptyList(),
    val entries: List<SeriesEntry> = emptyList(),
    val creates: List<SeriesCreate> = emptyList(),
    val conflicts: List<SeriesConflict> = emptyList(),
    val summary: SeriesSummary? = null,
) {
    val blocked: Boolean get() = conflicts.isNotEmpty()
}

@Serializable
data class SeriesMoved(
    @SerialName("plan_id") val planId: String,
    @SerialName("from_on") val fromOn: CalendarDate,
    @SerialName("to_on") val toOn: CalendarDate,
)

@Serializable
data class SeriesKept(
    @SerialName("plan_id") val planId: String,
    val reason: String? = null,
)

@Serializable
data class SeriesCreated(
    @SerialName("plan_id") val planId: String,
    @SerialName("planned_on") val plannedOn: CalendarDate,
)

/** `POST /api/plan-series/apply`: what was written, and the source's plans after it. */
@Serializable
data class SeriesApplied(
    val source: SeriesSourceInfo,
    val change: SeriesChange,
    val revision: String,
    val moved: List<SeriesMoved> = emptyList(),
    val edited: List<SeriesEdited> = emptyList(),
    val skipped: List<SeriesSkipped> = emptyList(),
    val kept: List<SeriesKept> = emptyList(),
    val created: List<SeriesCreated> = emptyList(),
    @SerialName("source_updated_at") val sourceUpdatedAt: String? = null,
    val plans: List<Plan> = emptyList(),
)

@Serializable
data class SeriesEdited(
    @SerialName("plan_id") val planId: String,
)

@Serializable
data class SeriesSkipped(
    @SerialName("plan_id") val planId: String,
)
