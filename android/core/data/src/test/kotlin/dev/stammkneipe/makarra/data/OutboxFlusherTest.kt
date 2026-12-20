package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.ErrorDetails
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.NewPlan
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.ParkedEntry
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.SessionChange
import dev.stammkneipe.makarra.model.SetPatch
import dev.stammkneipe.makarra.model.TemplateWeights
import dev.stammkneipe.makarra.model.TemplateWrite
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.KSerializer
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
class OutboxFlusherTest {
    private val db = inMemoryDatabase()
    private val outbox = RoomOutbox(db)
    private val api = FakeApi()
    private var signOuts = 0
    private val flusher = OutboxFlusher(outbox, api, onUnauthorized = { signOuts += 1 })

    @After
    fun close() = db.close()

    @Test
    fun emptyOutboxIsDoneWithoutCallingTheApi() =
        runTest {
            assertEquals(FlushResult.Done, flusher.flush())
            assertEquals(emptyList(), api.calls)
        }

    @Test
    fun rowsAreSentInOrderAndRemovedOnSuccess() =
        runTest {
            enqueue("1", OutboxKind.CreateSession, CreateSessionPayload.serializer(), strength("app-1"))
            enqueue("2", OutboxKind.PatchPlan, PatchPlanPayload.serializer(), planDone)
            deleteSession("3", "s0")
            enqueue("4", OutboxKind.DeletePlan, DeletePlanPayload.serializer(), DeletePlanPayload("p9"))
            api.strengthReply = { Idempotent(Rows.strength("s1", it.clientRequestId), replayed = false) }
            api.planStatusReply = { Rows.plan(it, PlanStatus.Done) }

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(
                listOf("createStrength app-1", "updatePlanStatus p1 Done s1", "deleteSession s0", "deletePlan p9"),
                api.calls,
            )
            assertEquals(emptyList(), outbox.pending())
        }

    @Test
    fun aQueuedCancelReleasesThePlanOnTheServer() =
        runTest {
            val payload = CancelPlanPayload("p7", "2026-12-09T17:00:00Z")
            enqueue("1", OutboxKind.CancelPlan, CancelPlanPayload.serializer(), payload)
            api.cancelPlanReply = { Rows.plan(it, PlanStatus.Planned) }

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(listOf("cancelPlan p7"), api.calls)
            assertEquals(emptyList(), outbox.pending())
        }

    @Test
    fun aStaleQueuedCancelIsDroppedInsteadOfRetried() =
        runTest {
            val payload = CancelPlanPayload("p7", "old-session")
            enqueue("1", OutboxKind.CancelPlan, CancelPlanPayload.serializer(), payload)
            api.cancelPlanReply = {
                throw ApiFailure.Conflict(ErrorBody(ErrorCode.Conflict, "A newer session holds it.", null))
            }

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(emptyList(), outbox.pending())
            assertEquals(emptyList(), outbox.parked())
        }

    @Test
    fun replayedCreateRemovesTheRow() =
        runTest {
            enqueue("1", OutboxKind.CreateSession, CreateSessionPayload.serializer(), bike("app-b"))
            api.bikeReply = { Idempotent(Rows.bike("b1"), replayed = true) }

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(listOf("createBike app-b"), api.calls)
            assertEquals(emptyList(), outbox.pending())
        }

    @Test
    fun networkErrorStopsTheQueueAndCountsAnAttemptOnTheFailedRow() =
        runTest {
            val payload = DeleteBodyweightPayload("w1")
            val first = enqueue("1", OutboxKind.DeleteBodyweight, DeleteBodyweightPayload.serializer(), payload)
            val second = deleteSession("2", "s1")
            val offline = ApiFailure.Network(IOException("offline"))
            api.beforeWrite = { throw offline }

            val result = flusher.flush()

            assertSame(offline, assertIs<FlushResult.Stopped>(result).failure)
            assertEquals(listOf("deleteBodyweight w1"), api.calls)
            assertEquals(listOf(first.copy(attempts = 1), second), outbox.pending())
        }

    @Test
    fun unavailableStopsAndCountsAnAttempt() =
        runTest {
            val row = deleteSession("1", "s1", attempts = 2)
            api.beforeWrite = { throw ApiFailure.Unavailable(retryAfterSeconds = 60) }

            assertIs<ApiFailure.Unavailable>(assertIs<FlushResult.Stopped>(flusher.flush()).failure)

            assertEquals(listOf(row.copy(attempts = 3)), outbox.pending())
        }

    @Test
    fun unauthorizedSignsOutAndKeepsEveryRowWithoutCountingAnAttempt() =
        runTest {
            val first = deleteSession("1", "s1")
            val second = deleteSession("2", "s2")
            api.beforeWrite = { throw ApiFailure.Unauthorized(null) }

            assertIs<ApiFailure.Unauthorized>(assertIs<FlushResult.Stopped>(flusher.flush()).failure)

            assertEquals(1, signOuts)
            assertEquals(listOf("deleteSession s1"), api.calls)
            assertEquals(listOf(first, second), outbox.pending())
        }

    @Test
    fun validationDropsTheRowAndContinues() =
        runTest {
            val body = NewBodyweight(CalendarDate("2026-12-08"), weightKg = -1.0, notes = null)
            enqueue(
                "1",
                OutboxKind.CreateBodyweight,
                CreateBodyweightPayload.serializer(),
                CreateBodyweightPayload(body),
            )
            deleteSession("2", "s1")
            api.beforeWrite = { route ->
                if (route.startsWith("createBodyweight")) throw ApiFailure.Validation(error(ErrorCode.Validation))
            }

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(listOf("createBodyweight 2026-12-08", "deleteSession s1"), api.calls)
            assertEquals(emptyList(), outbox.pending())
        }

    @Test
    fun takenBodyweightDayBecomesAPatchOfTheHolderAndLaterRowsAreSent() =
        runTest {
            val first = CreateBodyweightPayload(NewBodyweight(CalendarDate("2026-12-08"), 82.0, notes = null))
            val second = CreateBodyweightPayload(NewBodyweight(CalendarDate("2026-12-08"), 81.5, notes = "evening"))
            enqueue("1", OutboxKind.CreateBodyweight, CreateBodyweightPayload.serializer(), first)
            enqueue("2", OutboxKind.CreateBodyweight, CreateBodyweightPayload.serializer(), second, attempts = 1)
            enqueue("3", OutboxKind.CreateSession, CreateSessionPayload.serializer(), strength("app-1"))
            var created = 0
            val patched = mutableListOf<String>()
            api.createBodyweightReply = { body ->
                created += 1
                if (created == 2) throw ApiFailure.Conflict(taken("w1"))
                Rows.bodyweight("w1").copy(measuredOn = body.measuredOn, weightKg = body.weightKg)
            }
            api.updateBodyweightReply = { id ->
                patched += id
                Rows.bodyweight(id)
            }
            api.strengthReply = { Idempotent(Rows.strength("s1", it.clientRequestId), replayed = false) }

            assertEquals(FlushResult.Done, flusher.flush())

            val day = "createBodyweight 2026-12-08"
            assertEquals(listOf(day, day, "updateBodyweight w1", "createStrength app-1"), api.calls)
            assertEquals(listOf("w1"), patched)
            assertEquals(emptyList(), outbox.pending())
        }

    @Test
    fun rewrittenBodyweightThatStillFailsKeepsItsIdAttemptsAndPatchPayload() =
        runTest {
            val body = NewBodyweight(CalendarDate("2026-12-08"), 81.5, notes = null)
            val create = CreateBodyweightPayload(body)
            val row = enqueue("1", OutboxKind.CreateBodyweight, CreateBodyweightPayload.serializer(), create, 2)
            val offline = ApiFailure.Network(IOException("offline"))
            api.createBodyweightReply = { throw ApiFailure.Conflict(taken("w1")) }
            api.updateBodyweightReply = { throw offline }

            assertSame(offline, assertIs<FlushResult.Stopped>(flusher.flush()).failure)

            val patch = encodeOutboxPayload(PatchBodyweightPayload.serializer(), PatchBodyweightPayload("w1", body))
            val rewritten = row.copy(kind = OutboxKind.PatchBodyweight, payloadJson = patch, attempts = 3)
            assertEquals(listOf(rewritten), outbox.pending())
        }

    @Test
    fun permanentConflictIsParkedAndDoesNotBlockLaterRows() =
        runTest {
            val plan = enqueue("1", OutboxKind.PatchPlan, PatchPlanPayload.serializer(), planDone)
            deleteSession("2", "s1")
            api.beforeWrite = { route ->
                if (route.startsWith("updatePlanStatus")) throw ApiFailure.Conflict(error(ErrorCode.Conflict))
            }

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(listOf("updatePlanStatus p1 Done s1", "deleteSession s1"), api.calls)
            assertEquals(emptyList(), outbox.pending())
            assertEquals(listOf(ParkedEntry(plan, "409 Conflict: rejected")), outbox.parked())
        }

    @Test
    fun parkedRowIsNotSentAgain() =
        runTest {
            enqueue("1", OutboxKind.PatchPlan, PatchPlanPayload.serializer(), planDone)
            api.beforeWrite = { throw ApiFailure.Forbidden(error(ErrorCode.Forbidden)) }
            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(listOf("updatePlanStatus p1 Done s1"), api.calls)
            assertEquals(1, outbox.parked().size)
        }

    @Test
    fun deleteOfAGoneTargetIsDroppedAndTheFlushContinues() =
        runTest {
            deleteSession("1", "s-gone")
            deleteSession("2", "s1")
            api.beforeWrite = { route ->
                if (route == "deleteSession s-gone") throw ApiFailure.NotFound(error(ErrorCode.NotFound))
            }

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(listOf("deleteSession s-gone", "deleteSession s1"), api.calls)
            assertEquals(emptyList(), outbox.pending())
        }

    @Test
    fun bodyweightPatchAndTemplatePatchCallTheirRoutes() =
        runTest {
            val body = NewBodyweight(CalendarDate("2026-12-08"), 82.0, notes = null)
            val write = TemplateWrite("app-t", "Pull", null, listOf(2), TemplateWeights.Fixed, true, emptyList())
            val patch = PatchBodyweightPayload("w1", body)
            enqueue("1", OutboxKind.PatchBodyweight, PatchBodyweightPayload.serializer(), patch)
            val template = PatchTemplatePayload.of("t1", write)
            enqueue("2", OutboxKind.PatchTemplate, PatchTemplatePayload.serializer(), template)
            api.updateBodyweightReply = { Rows.bodyweight(it) }
            api.updateTemplateReply = { Rows.template(it) }

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(listOf("updateBodyweight w1", "updateTemplate t1 Pull"), api.calls)
        }

    @Test
    fun historyEditsCallTheirRoutesInQueueOrder() =
        runTest {
            val notes = PatchSessionPayload("s1", SessionChange.Notes("Push"))
            enqueue("1", OutboxKind.PatchSession, PatchSessionPayload.serializer(), notes)
            val weight = PatchSetPayload("s1", "t1", SetPatch(weightKg = 82.5))
            enqueue("2", OutboxKind.PatchSet, PatchSetPayload.serializer(), weight)
            enqueue("3", OutboxKind.DeleteSet, DeleteSetPayload.serializer(), DeleteSetPayload("s1", "t2"))
            val entry = DeleteSessionExercisePayload("s1", "e2")
            enqueue("4", OutboxKind.DeleteSessionExercise, DeleteSessionExercisePayload.serializer(), entry)
            enqueue("5", OutboxKind.DeleteTemplate, DeleteTemplatePayload.serializer(), DeleteTemplatePayload("tpl"))
            api.sessionReply = { Rows.session(it) }
            api.setReply = { Rows.set(it) }

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(
                listOf(
                    "updateSession s1 Notes",
                    "updateSet t1",
                    "deleteSet t2",
                    "deleteSessionExercise e2",
                    "deleteTemplate tpl",
                ),
                api.calls,
            )
            assertEquals(emptyList(), outbox.pending())
        }

    @Test
    fun rowThisBuildCannotSendStaysQueuedAndTheRestIsSent() =
        runTest {
            val garbled = OutboxEntry(LocalId("1"), OutboxKind.DeleteSession, "{not json", at(1), attempts = 0)
            outbox.enqueue(garbled)
            deleteSession("3", "s1")

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(listOf("deleteSession s1"), api.calls)
            assertEquals(listOf(garbled), outbox.pending())
        }

    @Test
    fun queuedPlanIsPostedWithItsRequestIdAndRemoved() =
        runTest {
            val body = NewPlan("app-plan", CalendarDate("2026-12-09"), "Push", null, emptyList())
            enqueue("1", OutboxKind.CreatePlan, CreatePlanPayload.serializer(), CreatePlanPayload(body))
            api.createPlanReply = { Idempotent(Rows.plan("p1", PlanStatus.Planned), replayed = true) }

            assertEquals(FlushResult.Done, flusher.flush())

            assertEquals(listOf("createPlan app-plan"), api.calls)
            assertEquals(emptyList(), outbox.pending())
        }

    private var clock = 0L

    private val planDone = PatchPlanPayload("p1", PlanStatus.Done, "s1")

    private suspend fun deleteSession(
        id: String,
        sessionId: String,
        attempts: Int = 0,
    ): OutboxEntry {
        val payload = DeleteSessionPayload(sessionId)
        return enqueue(id, OutboxKind.DeleteSession, DeleteSessionPayload.serializer(), payload, attempts)
    }

    private fun at(seconds: Long): Instant = Instant.parse("2026-12-08T18:00:00Z").plusSeconds(seconds)

    private suspend fun <T> enqueue(
        id: String,
        kind: OutboxKind,
        serializer: KSerializer<T>,
        payload: T,
        attempts: Int = 0,
    ): OutboxEntry {
        clock += 10
        val entry = OutboxEntry(LocalId(id), kind, encodeOutboxPayload(serializer, payload), at(clock), attempts)
        outbox.enqueue(entry)
        return entry
    }

    private fun strength(id: String): CreateSessionPayload = CreateSessionPayload.Strength(Rows.newStrength(id))

    private fun bike(id: String): CreateSessionPayload = CreateSessionPayload.Bike(Rows.newBike(id))

    private fun error(code: ErrorCode) = ErrorBody(code, "rejected", details = null)

    private fun taken(holder: String): ErrorBody {
        val details = ErrorDetails(id = holder, reason = "measured_on_taken")
        return ErrorBody(ErrorCode.Conflict, "taken", details)
    }
}
