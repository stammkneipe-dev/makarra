package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.ErrorDetails
import dev.stammkneipe.makarra.model.OutboxKind
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals

class RowOutcomeTest {
    private val conflict = ErrorBody(ErrorCode.Conflict, "Already done.", details = null)
    private val missing = ErrorBody(ErrorCode.NotFound, "Not found.", details = null)

    @Test
    fun connectivityAndServerErrorsRetryForEveryKind() {
        val outdated = ErrorBody(ErrorCode.ClientOutdated, "Update.", details = null)
        OutboxKind.entries.forEach { kind ->
            assertEquals(RowOutcome.Retry, outcomeOf(kind, ApiFailure.Network(IOException("offline"))))
            assertEquals(RowOutcome.Retry, outcomeOf(kind, ApiFailure.Unavailable(retryAfterSeconds = null)))
            assertEquals(RowOutcome.Retry, outcomeOf(kind, ApiFailure.ClientOutdated(outdated)))
            assertEquals(RowOutcome.Retry, outcomeOf(kind, ApiFailure.Http(500, null)))
            assertEquals(RowOutcome.Retry, outcomeOf(kind, ApiFailure.Http(502, null)))
        }
    }

    @Test
    fun unauthorizedSignsOutAndValidationDropsForEveryKind() {
        val invalid = ErrorBody(ErrorCode.Validation, "Bad.", details = null)
        OutboxKind.entries.forEach { kind ->
            assertEquals(RowOutcome.SignOut, outcomeOf(kind, ApiFailure.Unauthorized(null)))
            assertEquals(RowOutcome.Drop, outcomeOf(kind, ApiFailure.Validation(invalid)))
        }
    }

    @Test
    fun notFoundDropsWhenTheTargetIsGoneAndParksACreate() {
        val gone =
            listOf(
                OutboxKind.DeleteSession,
                OutboxKind.DeleteBodyweight,
                OutboxKind.DeletePlan,
                OutboxKind.PatchPlan,
                OutboxKind.PatchTemplate,
                OutboxKind.PatchSession,
                OutboxKind.PatchSet,
                OutboxKind.DeleteSet,
                OutboxKind.DeleteSessionExercise,
                OutboxKind.DeleteTemplate,
                OutboxKind.CancelPlan,
            )
        gone.forEach { assertEquals(RowOutcome.Drop, outcomeOf(it, ApiFailure.NotFound(missing))) }
        val parked = RowOutcome.Park("404 NotFound: Not found.")
        listOf(OutboxKind.CreateSession, OutboxKind.CreateBodyweight, OutboxKind.PatchBodyweight, OutboxKind.CreatePlan)
            .forEach { assertEquals(parked, outcomeOf(it, ApiFailure.NotFound(missing))) }
    }

    @Test
    fun takenBodyweightDayRewritesOnlyABodyweightCreateWithAHolder() {
        val taken = ErrorBody(ErrorCode.Conflict, "Taken.", ErrorDetails(id = "w1", reason = "measured_on_taken"))
        assertEquals(RowOutcome.Rewrite("w1"), outcomeOf(OutboxKind.CreateBodyweight, ApiFailure.Conflict(taken)))
        assertEquals(
            RowOutcome.Park("409 measured_on_taken: Taken."),
            outcomeOf(OutboxKind.PatchBodyweight, ApiFailure.Conflict(taken)),
        )
        val holderDeleted = taken.copy(details = ErrorDetails(reason = "measured_on_taken"))
        assertEquals(
            RowOutcome.Park("409 measured_on_taken: Taken."),
            outcomeOf(OutboxKind.CreateBodyweight, ApiFailure.Conflict(holderDeleted)),
        )
    }

    @Test
    fun otherPermanentFailuresPark() {
        val forbidden = ErrorBody(ErrorCode.Forbidden, "No.", details = null)
        assertEquals(
            RowOutcome.Park("409 Conflict: Already done."),
            outcomeOf(OutboxKind.PatchPlan, ApiFailure.Conflict(conflict)),
        )
        // A stale cancel names an old session; a newer one holds the lock and must stay.
        assertEquals(RowOutcome.Drop, outcomeOf(OutboxKind.CancelPlan, ApiFailure.Conflict(conflict)))
        assertEquals(
            RowOutcome.Park("403 Forbidden: No."),
            outcomeOf(OutboxKind.PatchTemplate, ApiFailure.Forbidden(forbidden)),
        )
        assertEquals(RowOutcome.Park("413"), outcomeOf(OutboxKind.CreateSession, ApiFailure.Http(413, null)))
    }
}
