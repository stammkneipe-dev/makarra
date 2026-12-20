package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.NewPlan
import dev.stammkneipe.makarra.model.NewStrengthSession
import dev.stammkneipe.makarra.model.NewSwimSession
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.SessionChange
import dev.stammkneipe.makarra.model.SetPatch
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateWeights
import dev.stammkneipe.makarra.model.TemplateWrite
import dev.stammkneipe.makarra.model.Weekday
import dev.stammkneipe.makarra.network.MakarraJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The `payloadJson` of each OutboxKind. A caller encodes the payload with [encodeOutboxPayload] and the
 * same kind; OutboxFlusher decodes it by kind. These shapes live on the device only, never on the wire.
 */

/** [OutboxKind.CreateSession]. Tagged by `type`, like the session JSON of the API. */
@Serializable
sealed interface CreateSessionPayload {
    @Serializable
    @SerialName("strength")
    data class Strength(
        val body: NewStrengthSession,
    ) : CreateSessionPayload

    @Serializable
    @SerialName("bike")
    data class Bike(
        val body: NewBikeSession,
    ) : CreateSessionPayload

    @Serializable
    @SerialName("swim")
    data class Swim(
        val body: NewSwimSession,
    ) : CreateSessionPayload
}

/** [OutboxKind.PatchPlan]: `PATCH /api/plans/{id}` with a status, usually `done` after finish. */
@Serializable
data class PatchPlanPayload(
    val planId: String,
    val status: PlanStatus,
    val sessionId: String?,
    /** Exercises the workout swapped out (issue #276); empty on payloads queued before it. */
    val swappedExerciseIds: List<String> = emptyList(),
)

/** [OutboxKind.DeletePlan]. */
@Serializable
data class DeletePlanPayload(
    val planId: String,
)

/** [OutboxKind.CancelPlan]: `POST /api/plans/{id}/cancel` after the local draft was discarded offline. */
@Serializable
data class CancelPlanPayload(
    val planId: String,
    /** The session this cancel belongs to; a newer one must not be unlocked by it. */
    val expectedStartedAt: String,
)

/** [OutboxKind.CreateBodyweight]. */
@Serializable
data class CreateBodyweightPayload(
    val body: NewBodyweight,
)

/** [OutboxKind.PatchBodyweight]. */
@Serializable
data class PatchBodyweightPayload(
    val id: String,
    val body: NewBodyweight,
)

/** [OutboxKind.DeleteBodyweight]. */
@Serializable
data class DeleteBodyweightPayload(
    val id: String,
)

/** [OutboxKind.PatchTemplate]: the fields of [TemplateWrite] plus the template id. */
@Serializable
data class PatchTemplatePayload(
    val id: String,
    val clientRequestId: String,
    val title: String,
    val notes: String?,
    val weekdays: List<Weekday>,
    val weights: TemplateWeights,
    val paused: Boolean,
    val exercises: List<TemplateExercise>,
) {
    fun toWrite(): TemplateWrite = TemplateWrite(clientRequestId, title, notes, weekdays, weights, paused, exercises)

    companion object {
        fun of(
            id: String,
            write: TemplateWrite,
        ): PatchTemplatePayload =
            PatchTemplatePayload(
                id = id,
                clientRequestId = write.clientRequestId,
                title = write.title,
                notes = write.notes,
                weekdays = write.weekdays,
                weights = write.weights,
                paused = write.paused,
                exercises = write.exercises,
            )
    }
}

/** [OutboxKind.CreatePlan]: a one-off plan made offline; its `client_request_id` makes the retry a replay. */
@Serializable
data class CreatePlanPayload(
    val body: NewPlan,
)

/** [OutboxKind.DeleteSession]. */
@Serializable
data class DeleteSessionPayload(
    val id: String,
)

/** [OutboxKind.PatchSession]: one field of a logged workout. [sessionId] is also the target. */
@Serializable
data class PatchSessionPayload(
    val sessionId: String,
    val change: SessionChange,
)

/** [OutboxKind.PatchSet]: the changed fields of one set of [sessionId]. */
@Serializable
data class PatchSetPayload(
    val sessionId: String,
    val setId: String,
    val patch: SetPatch,
)

/** [OutboxKind.DeleteSet]. */
@Serializable
data class DeleteSetPayload(
    val sessionId: String,
    val setId: String,
)

/** [OutboxKind.DeleteSessionExercise]: one exercise of a logged workout with all its sets. */
@Serializable
data class DeleteSessionExercisePayload(
    val sessionId: String,
    val entryId: String,
)

/** [OutboxKind.DeleteTemplate]. */
@Serializable
data class DeleteTemplatePayload(
    val id: String,
)

/** Encodes [payload] for an `OutboxEntry.payloadJson` with the one shared [MakarraJson]. */
fun <T> encodeOutboxPayload(
    serializer: KSerializer<T>,
    payload: T,
): String = MakarraJson.encodeToString(serializer, payload)
