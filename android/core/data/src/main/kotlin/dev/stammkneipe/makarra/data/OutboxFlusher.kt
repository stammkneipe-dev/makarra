package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.network.MakarraJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException

sealed interface FlushResult {
    /** Every row this build can send was sent or dropped as invalid. Unsendable rows may remain queued. */
    data object Done : FlushResult

    /** The flush stopped at a row. That row and every later row stay queued. */
    data class Stopped(
        val failure: ApiFailure,
    ) : FlushResult
}

/**
 * Sends queued finished work in [Outbox.pending] order (PLAN.md section 7). It never touches the draft.
 *
 * Per row: success, including a replayed create, removes it. `Network` and `Unavailable` count an attempt
 * and stop. `Unauthorized` calls [onUnauthorized] and stops without counting. `Validation` drops the row,
 * since the same payload cannot succeed, and goes on. Any other server failure counts an attempt and stops,
 * so no data is dropped without a rule for it.
 *
 * A row this build cannot send stays queued and is passed over: a payload that does not decode, or
 * [OutboxKind.CreatePlan], which has no [MakarraApi] call yet.
 */
class OutboxFlusher(
    private val outbox: Outbox,
    private val api: MakarraApi,
    private val onUnauthorized: suspend () -> Unit,
) {
    suspend fun flush(): FlushResult {
        val stopped =
            outbox.pending().firstNotNullOfOrNull { entry ->
                attempt(entry)?.let { failure -> settle(entry, failure) }
            }
        return stopped ?: FlushResult.Done
    }

    /**
     * Sends [entry] and removes it on success. Returns the [ApiFailure] when the server or network refused
     * it. A row this build cannot send stays queued and returns null.
     */
    private suspend fun attempt(entry: OutboxEntry): ApiFailure? =
        try {
            if (send(entry)) outbox.remove(entry.id)
            null
        } catch (failure: ApiFailure) {
            failure
        } catch (ignored: UnreadablePayload) {
            null
        }

    /** The one decision per failure. Null goes on to the next row. */
    private suspend fun settle(
        entry: OutboxEntry,
        failure: ApiFailure,
    ): FlushResult.Stopped? =
        when (failure) {
            is ApiFailure.Validation -> {
                outbox.remove(entry.id)
                null
            }
            is ApiFailure.Unauthorized -> {
                onUnauthorized()
                FlushResult.Stopped(failure)
            }
            is ApiFailure.Network,
            is ApiFailure.Unavailable,
            is ApiFailure.Conflict,
            is ApiFailure.NotFound,
            is ApiFailure.Forbidden,
            is ApiFailure.Http,
            -> {
                outbox.markAttempt(entry.id, entry.attempts + 1)
                FlushResult.Stopped(failure)
            }
        }

    /**
     * Decodes [entry] by kind and calls the API. `false` when this build has no call for the kind.
     * Throws [UnreadablePayload] when the payload does not decode. A response that does not decode is
     * not caught here, so a row is never passed over for a server reply.
     */
    private suspend fun send(entry: OutboxEntry): Boolean {
        val json = entry.payloadJson
        return when (entry.kind) {
            OutboxKind.CreateSession -> {
                when (val payload = decode(CreateSessionPayload.serializer(), json)) {
                    is CreateSessionPayload.Strength -> api.createStrength(payload.body)
                    is CreateSessionPayload.Bike -> api.createBike(payload.body)
                    is CreateSessionPayload.Swim -> api.createSwim(payload.body)
                }
                true
            }
            OutboxKind.PatchPlan -> {
                val payload = decode(PatchPlanPayload.serializer(), json)
                api.updatePlanStatus(payload.planId, payload.status, payload.sessionId)
                true
            }
            OutboxKind.CreateBodyweight -> {
                api.createBodyweight(decode(CreateBodyweightPayload.serializer(), json).body)
                true
            }
            OutboxKind.PatchBodyweight -> {
                val payload = decode(PatchBodyweightPayload.serializer(), json)
                api.updateBodyweight(payload.id, payload.body)
                true
            }
            OutboxKind.DeleteBodyweight -> {
                api.deleteBodyweight(decode(DeleteBodyweightPayload.serializer(), json).id)
                true
            }
            OutboxKind.PatchTemplate -> {
                val payload = decode(PatchTemplatePayload.serializer(), json)
                api.updateTemplate(payload.id, payload.toWrite())
                true
            }
            OutboxKind.DeleteSession -> {
                api.deleteSession(decode(DeleteSessionPayload.serializer(), json).id)
                true
            }
            OutboxKind.CreatePlan -> false
        }
    }

    private fun <T> decode(
        serializer: KSerializer<T>,
        json: String,
    ): T =
        try {
            MakarraJson.decodeFromString(serializer, json)
        } catch (failure: SerializationException) {
            throw UnreadablePayload(failure)
        }

    private class UnreadablePayload(
        failure: SerializationException,
    ) : Exception(failure)
}
