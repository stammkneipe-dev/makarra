package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.network.MakarraJson
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException

sealed interface FlushResult {
    /** Every row this build can send was sent, dropped or parked. Unsendable rows may remain queued. */
    data object Done : FlushResult

    /** The flush stopped at a row. That row and every later row stay queued. */
    data class Stopped(
        val failure: ApiFailure,
    ) : FlushResult
}

/**
 * Sends queued finished work in [Outbox.pending] order (PLAN.md section 7). It never touches the draft.
 *
 * Per row: success, including a replayed create, removes it. A failure is settled by [outcomeOf]; only a
 * [RowOutcome.Retry] or [RowOutcome.SignOut] stops the flush, so a row the server refuses for good never
 * blocks later rows (#210).
 *
 * A row this build cannot send stays queued and is passed over: a payload that does not decode.
 */
class OutboxFlusher(
    private val outbox: Outbox,
    private val api: MakarraApi,
    /** Called when the server took a row (sent, dropped or parked): the diagnostics' last-sync stamp. */
    private val onSynced: () -> Unit = {},
    private val onUnauthorized: suspend () -> Unit,
) {
    /** One flush at a time: two screens flushing together must not send the same row twice. */
    private val mutex = Mutex()

    /**
     * Runs [block] under the same lock as [flush]. A direct write and its supersede use this so an
     * in-flight older send cannot land between them; the lock never spans a recursive flush.
     */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    suspend fun flush(): FlushResult =
        exclusive {
            val stopped = outbox.pending().firstNotNullOfOrNull { entry -> deliver(entry) }
            stopped ?: FlushResult.Done
        }

    /** Sends [entry] and settles a failure. Null goes on to the next row. */
    private suspend fun deliver(entry: OutboxEntry): FlushResult.Stopped? {
        val failure = attempt(entry) ?: return null
        return settle(entry, failure)
    }

    /**
     * Sends [entry] and removes it on success. Returns the [ApiFailure] when the server or network refused
     * it. A row this build cannot send stays queued and returns null.
     */
    private suspend fun attempt(entry: OutboxEntry): ApiFailure? =
        try {
            if (send(entry)) {
                outbox.remove(entry.id)
                onSynced()
            }
            null
        } catch (failure: ApiFailure) {
            failure
        } catch (ignored: UnreadablePayload) {
            null
        }

    /** Carries out [outcomeOf] for [failure]. Null goes on to the next row. */
    private suspend fun settle(
        entry: OutboxEntry,
        failure: ApiFailure,
    ): FlushResult.Stopped? =
        when (val outcome = outcomeOf(entry.kind, failure)) {
            RowOutcome.Retry -> {
                outbox.markAttempt(entry.id, entry.attempts + 1)
                FlushResult.Stopped(failure)
            }
            RowOutcome.SignOut -> {
                onUnauthorized()
                FlushResult.Stopped(failure)
            }
            RowOutcome.Drop -> {
                outbox.remove(entry.id)
                onSynced()
                null
            }
            is RowOutcome.Park -> {
                outbox.park(entry.id, outcome.reason)
                onSynced()
                null
            }
            // A PatchBodyweight row never maps to Rewrite, so this recurses at most once.
            is RowOutcome.Rewrite -> deliver(patchOf(entry, outcome.holderId))
        }

    /**
     * Turns a queued bodyweight create into a PATCH of the row that holds the day: same id, same place in
     * the queue, same attempts. The create already decoded, so its payload is readable.
     */
    private suspend fun patchOf(
        entry: OutboxEntry,
        holderId: String,
    ): OutboxEntry {
        val body = decode(CreateBodyweightPayload.serializer(), entry.payloadJson).body
        val payload = PatchBodyweightPayload(holderId, body)
        val patch =
            entry.copy(
                kind = OutboxKind.PatchBodyweight,
                payloadJson = encodeOutboxPayload(PatchBodyweightPayload.serializer(), payload),
            )
        outbox.enqueue(patch)
        return patch
    }

    /**
     * Decodes [entry] by kind and calls the API. `false` when this build has no call for the kind.
     * Throws [UnreadablePayload] when the payload does not decode. A response that does not decode is
     * not caught here, so a row is never passed over for a server reply. One branch per OutboxKind;
     * the count is the queue's vocabulary, not tangled logic.
     */
    @Suppress("CyclomaticComplexMethod") // One branch per OutboxKind.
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
                api.updatePlanStatus(payload.planId, payload.status, payload.sessionId, payload.swappedExerciseIds)
                true
            }
            OutboxKind.DeletePlan -> {
                api.deletePlan(decode(DeletePlanPayload.serializer(), json).planId)
                true
            }
            OutboxKind.CancelPlan -> {
                val payload = decode(CancelPlanPayload.serializer(), json)
                api.cancelPlan(payload.planId, payload.expectedStartedAt)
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
            OutboxKind.PatchSession,
            OutboxKind.PatchSet,
            OutboxKind.DeleteSet,
            OutboxKind.DeleteSessionExercise,
            OutboxKind.DeleteTemplate,
            -> sendEdit(entry.kind, json)
            OutboxKind.CreatePlan -> {
                api.createPlan(decode(CreatePlanPayload.serializer(), json).body)
                true
            }
        }
    }

    /** The history edits and the template delete; one call each, like [send]. */
    private suspend fun sendEdit(
        kind: OutboxKind,
        json: String,
    ): Boolean {
        when (kind) {
            OutboxKind.PatchSession -> {
                val payload = decode(PatchSessionPayload.serializer(), json)
                api.updateSession(payload.sessionId, payload.change)
            }
            OutboxKind.PatchSet -> {
                val payload = decode(PatchSetPayload.serializer(), json)
                api.updateSet(payload.setId, payload.patch)
            }
            OutboxKind.DeleteSet -> api.deleteSet(decode(DeleteSetPayload.serializer(), json).setId)
            OutboxKind.DeleteSessionExercise ->
                api.deleteSessionExercise(decode(DeleteSessionExercisePayload.serializer(), json).entryId)
            OutboxKind.DeleteTemplate -> api.deleteTemplate(decode(DeleteTemplatePayload.serializer(), json).id)
            else -> return false
        }
        return true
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
