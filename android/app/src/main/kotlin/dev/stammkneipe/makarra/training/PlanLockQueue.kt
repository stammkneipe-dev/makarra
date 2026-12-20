package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.data.CancelPlanPayload
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.ui.planning.decodeOutboxPayload

/**
 * Keeps a queued cancel from clearing a re-started session. The server replays a start on a still
 * started plan with the same `started_at`, so a cancel queued for the discarded draft would match
 * that replayed session too. Before a new start, the queued cancel of this plan is removed under the
 * flusher's lock (no send can be in flight), which is the equivalent of flushing it first but without
 * a recursive flush.
 */
class PlanLockQueue(
    private val outbox: Outbox,
    private val exclusive: suspend (suspend () -> Unit) -> Unit,
) {
    suspend fun beforeStart(planId: String) {
        exclusive {
            for (entry in outbox.pending()) {
                val payload =
                    if (entry.kind == OutboxKind.CancelPlan) {
                        decodeOutboxPayload(CancelPlanPayload.serializer(), entry.payloadJson)
                    } else {
                        null
                    }
                if (payload?.planId == planId) outbox.remove(entry.id)
            }
        }
    }
}
