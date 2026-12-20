package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.NewPlan
import dev.stammkneipe.makarra.model.SessionChange
import dev.stammkneipe.makarra.model.SetPatch
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateSet
import dev.stammkneipe.makarra.model.TemplateWeights
import dev.stammkneipe.makarra.model.TemplateWrite
import dev.stammkneipe.makarra.model.Weekday
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// The server reads request bodies with strict Zod objects (src/*-schemas.ts): an unknown key or a null
// where the schema says optional is a 400. These shapes carry only the keys the server accepts.

/** One set of `TemplateCreate.exercises[].sets` / `warmup_sets`: no id, number, or role on the wire. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
internal data class TemplateSetBody(
    val reps: Int,
    @SerialName("weight_kg") val weightKg: Double?,
    @SerialName("rest_seconds") val restSeconds: Int,
    // Not nullable on the server: a rep set leaves the key out.
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("duration_s") val durationS: Int? = null,
    @SerialName("distance_m") val distanceM: Int?,
    val level: Int?,
)

@Serializable
internal data class TemplateExerciseBody(
    @SerialName("exercise_id") val exerciseId: String,
    val notes: String?,
    val superset: Int?,
    @SerialName("warmup_sets") val warmupSets: List<TemplateSetBody>,
    val sets: List<TemplateSetBody>,
)

/**
 * `POST /api/templates` with [clientRequestId], `PATCH /api/templates/{id}` without it:
 * the patch schema has no such key.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
internal data class TemplateBody(
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("client_request_id") val clientRequestId: String? = null,
    val title: String,
    val notes: String?,
    val weekdays: List<Weekday>,
    val weights: TemplateWeights,
    val paused: Boolean,
    val exercises: List<TemplateExerciseBody>,
)

internal fun TemplateWrite.toBody(withRequestId: Boolean): TemplateBody =
    TemplateBody(
        clientRequestId = clientRequestId.takeIf { withRequestId },
        title = title,
        notes = notes,
        weekdays = weekdays,
        weights = weights,
        paused = paused,
        exercises = exercises.map(TemplateExercise::toBody),
    )

internal fun TemplateExercise.toBody(): TemplateExerciseBody =
    TemplateExerciseBody(
        exerciseId = exerciseId,
        notes = notes,
        superset = superset,
        warmupSets = warmupSets.map(TemplateSet::toBody),
        sets = sets.map(TemplateSet::toBody),
    )

private fun TemplateSet.toBody(): TemplateSetBody =
    TemplateSetBody(
        reps = reps,
        weightKg = weightKg,
        restSeconds = restSeconds,
        durationS = durationS,
        distanceM = distanceM,
        level = level,
    )

/** `SessionPatch` is a strict object: one key per change, nothing else. */
internal fun SessionChange.toJson(): JsonObject =
    when (this) {
        is SessionChange.PerformedOn -> buildJsonObject { put("performed_on", date.iso) }
        is SessionChange.Notes -> buildJsonObject { put("notes", notes) }
        is SessionChange.Order ->
            buildJsonObject {
                put(
                    "exercise_order",
                    buildJsonArray {
                        entries.forEach { entry ->
                            add(
                                buildJsonObject {
                                    put("id", entry.id)
                                    put("superset", entry.superset)
                                },
                            )
                        }
                    },
                )
            }
    }

/** Only the changed keys: a key left out keeps the stored value (`mergeSet` in `src/routes/sets.ts`). */
internal fun SetPatch.toJson(): JsonObject =
    buildJsonObject {
        reps?.let { put("reps", it) }
        weightKg?.let { put("weight_kg", it) }
        durationS?.let { put("duration_s", it) }
        level?.let { put("level", it.value) }
        setType?.let { put("set_type", it.wire) }
        rpe?.let { put("rpe", it.value) }
        rir?.let { put("rir", it.value) }
        warmup?.let { put("warmup", it) }
    }

/** `POST /api/plans`: the same exercise shape as a template. A blank note stays out. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
internal data class PlanBody(
    @SerialName("client_request_id") val clientRequestId: String,
    @SerialName("planned_on") val plannedOn: CalendarDate,
    val title: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val notes: String? = null,
    val exercises: List<TemplateExerciseBody>,
)

internal fun NewPlan.toBody(): PlanBody =
    PlanBody(
        clientRequestId = clientRequestId,
        plannedOn = plannedOn,
        title = title,
        notes = notes,
        exercises = exercises.map(TemplateExercise::toBody),
    )
