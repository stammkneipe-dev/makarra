package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.OutboxKind

/** What [OutboxFlusher] does with a row the server or network refused. A sent row is simply removed. */
sealed interface RowOutcome {
    /** Connectivity or server trouble: count an attempt and stop, since later rows would fail too. */
    data object Retry : RowOutcome

    /** The token is gone: sign out and stop without counting an attempt. */
    data object SignOut : RowOutcome

    /** Nothing left to do: the payload is invalid or the target is already gone. Remove and go on. */
    data object Drop : RowOutcome

    /** PLAN.md "409 means PATCH": send the bodyweight create as a PATCH of the row [holderId] in this flush. */
    data class Rewrite(
        val holderId: String,
    ) : RowOutcome

    /** Can never succeed as queued: keep the row, take it out of the queue, go on. Never a silent drop. */
    data class Park(
        val reason: String,
    ) : RowOutcome
}

private const val MEASURED_ON_TAKEN = "measured_on_taken"
private const val FIRST_SERVER_ERROR = 500
private const val HTTP_FORBIDDEN = 403
private const val HTTP_NOT_FOUND = 404
private const val HTTP_CONFLICT = 409

/** Kinds whose 404 means the target is gone already, which is what the row wanted or no longer matters. */
private val goneIsDone =
    setOf(
        OutboxKind.DeleteSession,
        OutboxKind.DeleteBodyweight,
        OutboxKind.DeletePlan,
        OutboxKind.CancelPlan,
        OutboxKind.PatchPlan,
        OutboxKind.PatchTemplate,
        OutboxKind.PatchSession,
        OutboxKind.PatchSet,
        OutboxKind.DeleteSet,
        OutboxKind.DeleteSessionExercise,
        OutboxKind.DeleteTemplate,
    )

/** The one table of (kind, failure) to outcome (#210). Pure, so each cell is tested on its own. */
fun outcomeOf(
    kind: OutboxKind,
    failure: ApiFailure,
): RowOutcome =
    when (failure) {
        is ApiFailure.Network, is ApiFailure.Unavailable, is ApiFailure.ClientOutdated -> RowOutcome.Retry
        is ApiFailure.Unauthorized -> RowOutcome.SignOut
        is ApiFailure.Validation -> RowOutcome.Drop
        is ApiFailure.NotFound -> if (kind in goneIsDone) RowOutcome.Drop else park(HTTP_NOT_FOUND, failure.body)
        is ApiFailure.Conflict ->
            when {
                // The session this cancel named is gone and a newer one may hold the lock: drop, never retry.
                kind == OutboxKind.CancelPlan -> RowOutcome.Drop
                else -> holderOf(kind, failure.body)?.let(RowOutcome::Rewrite) ?: park(HTTP_CONFLICT, failure.body)
            }
        is ApiFailure.Forbidden -> park(HTTP_FORBIDDEN, failure.body)
        is ApiFailure.Http ->
            if (failure.status >= FIRST_SERVER_ERROR) RowOutcome.Retry else park(failure.status, failure.body)
    }

/** The id of the weigh-in that holds the day, when a bodyweight create hit `measured_on_taken`. */
private fun holderOf(
    kind: OutboxKind,
    body: ErrorBody,
): String? =
    body.details
        ?.takeIf { kind == OutboxKind.CreateBodyweight && it.reason == MEASURED_ON_TAKEN }
        ?.id

/** For example `409 active_run: A program run is active.` */
private fun park(
    status: Int,
    body: ErrorBody?,
): RowOutcome.Park {
    val head = listOfNotNull(status.toString(), body?.details?.reason ?: body?.code?.name).joinToString(" ")
    return RowOutcome.Park(listOfNotNull(head, body?.message).joinToString(": "))
}
