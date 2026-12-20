package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.PlanEditing

/**
 * The server lock around a planned live workout: start before training, cancel after a discard.
 * The ViewModel serializes both calls per workout, so a discard always sees the start's answer.
 */
interface PlanLock {
    /** Marks the unit started and returns the server's `started_at`, or null when unbound. */
    suspend fun started(planId: String): String?

    /**
     * Releases the lock after a discarded workout. Only the session [startedAt] names may be
     * cancelled: an unbound cancel could unlock a newer session and is never sent or queued.
     */
    suspend fun discarded(
        planId: String,
        startedAt: String?,
    )

    companion object {
        /** No server signal: tests and previews that do not exercise the lock. */
        val None: PlanLock =
            object : PlanLock {
                override suspend fun started(planId: String): String? = null

                override suspend fun discarded(
                    planId: String,
                    startedAt: String?,
                ) = Unit
            }
    }
}

/**
 * [PlanLock] over the contract. Capability-gated: an old server has neither route and the app keeps
 * its old behavior. Both calls are idempotent on the server, so a retry is safe. Offline: a start is
 * not queued (the local draft is the lock; a late start would be wrong), and a bound cancel is
 * queued through [queueCancel] with its `started_at`, so a newer session can never be unlocked by it.
 */
class ServerPlanLock(
    private val api: MakarraApi,
    private val capabilities: suspend () -> PlanEditing?,
    private val queueCancel: suspend (planId: String, startedAt: String) -> Unit = { _, _ -> },
    private val onUnauthorized: suspend () -> Unit = {},
    /** Runs before a start: drops a queued cancel of this plan, so it cannot clear the replayed session. */
    private val beforeStart: suspend (String) -> Unit = {},
) : PlanLock {
    override suspend fun started(planId: String): String? {
        if (capabilities()?.start != true) return null
        beforeStart(planId)
        return try {
            api.startPlan(planId).startedAt
        } catch (failure: ApiFailure) {
            handle(failure, planId, startedAt = null)
            null
        }
    }

    override suspend fun discarded(
        planId: String,
        startedAt: String?,
    ) {
        if (startedAt == null || capabilities()?.cancel != true) return
        try {
            api.cancelPlan(planId, startedAt)
        } catch (failure: ApiFailure) {
            handle(failure, planId, startedAt)
        }
    }

    private suspend fun handle(
        failure: ApiFailure,
        planId: String,
        startedAt: String?,
    ) {
        when (failure) {
            is ApiFailure.Unauthorized -> onUnauthorized()
            is ApiFailure.Network, is ApiFailure.Unavailable -> {
                if (startedAt != null) queueCancel(planId, startedAt)
            }
            // Stale: a newer session holds the lock now. Done, gone or refused: nothing to retry.
            else -> Unit
        }
    }
}
