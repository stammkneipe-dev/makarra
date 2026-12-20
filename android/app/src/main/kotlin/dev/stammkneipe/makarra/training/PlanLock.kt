package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.PlanEditing

/**
 * The server lock around a planned live workout: start before training, cancel after a discard.
 * Two no-op or real implementations, so the ViewModel and its tests do not need the API.
 */
interface PlanLock {
    /** Marks the unit started on the server; a failure never blocks the local workout. */
    suspend fun started(planId: String)

    /** Releases the lock after a discarded workout; the plan is not cancelled on completion. */
    suspend fun discarded(planId: String)

    companion object {
        /** No server signal: tests and previews that do not exercise the lock. */
        val None: PlanLock =
            object : PlanLock {
                override suspend fun started(planId: String) = Unit

                override suspend fun discarded(planId: String) = Unit
            }
    }
}

/**
 * [PlanLock] over the contract. Capability-gated: an old server has neither route and the app keeps
 * its old behavior. Both calls are idempotent on the server (a repeated start or cancel replays), so a
 * retry is safe. Offline: a start is not queued, since the local draft is the lock and a late start
 * would be wrong; a cancel is queued through [queueCancel], so a discarded workout does not leave the
 * unit locked once the server is reachable again.
 */
class ServerPlanLock(
    private val api: MakarraApi,
    private val capabilities: suspend () -> PlanEditing?,
    private val queueCancel: suspend (String) -> Unit = {},
    private val onUnauthorized: suspend () -> Unit = {},
) : PlanLock {
    override suspend fun started(planId: String) {
        if (capabilities()?.start != true) return
        attempt(planId, queuedCancel = false) { api.startPlan(planId) }
    }

    override suspend fun discarded(planId: String) {
        if (capabilities()?.cancel != true) return
        attempt(planId, queuedCancel = true) { api.cancelPlan(planId) }
    }

    private suspend fun attempt(
        planId: String,
        queuedCancel: Boolean,
        call: suspend () -> Unit,
    ) {
        try {
            call()
        } catch (failure: ApiFailure) {
            when (failure) {
                is ApiFailure.Unauthorized -> onUnauthorized()
                is ApiFailure.Network, is ApiFailure.Unavailable -> if (queuedCancel) queueCancel(planId)
                // Started elsewhere, done, or gone: the server's state wins over a queued intent.
                else -> Unit
            }
        }
    }
}
