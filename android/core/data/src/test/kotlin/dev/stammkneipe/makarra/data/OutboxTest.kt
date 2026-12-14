package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.ParkedEntry
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class OutboxTest {
    private val db = inMemoryDatabase()
    private val outbox = RoomOutbox(db)

    @After
    fun close() = db.close()

    private val early = entry("b", OutboxKind.CreateSession, "2026-12-08T18:00:00Z")
    private val late = entry("a", OutboxKind.PatchPlan, "2026-12-08T18:00:05Z")

    @Test
    fun pendingIsOrderedByCreatedAtNotInsertOrder() =
        runTest {
            outbox.enqueue(late)
            outbox.enqueue(early)

            assertEquals(listOf(early, late), outbox.pending())
        }

    @Test
    fun sameCreatedAtIsOrderedById() =
        runTest {
            val second = entry("b", OutboxKind.CreateBodyweight, "2026-12-08T18:00:00Z")
            val first = entry("a", OutboxKind.DeleteBodyweight, "2026-12-08T18:00:00Z")
            outbox.enqueue(second)
            outbox.enqueue(first)

            assertEquals(listOf(first, second), outbox.pending())
        }

    @Test
    fun markAttemptUpdatesOnlyThatRow() =
        runTest {
            outbox.enqueue(early)
            outbox.enqueue(late)

            outbox.markAttempt(early.id, 3)

            assertEquals(listOf(early.copy(attempts = 3), late), outbox.pending())
        }

    @Test
    fun removeDropsOneRow() =
        runTest {
            outbox.enqueue(early)
            outbox.enqueue(late)

            outbox.remove(early.id)

            assertEquals(listOf(late), outbox.pending())
        }

    @Test
    fun enqueueOfAQueuedIdReplacesThePayloadAndKeepsAttempts() =
        runTest {
            outbox.enqueue(early)
            outbox.markAttempt(early.id, 2)

            outbox.enqueue(early.copy(payloadJson = """{"v":2}""", createdAt = Instant.parse("2026-12-09T00:00:00Z")))

            assertEquals(listOf(early.copy(payloadJson = """{"v":2}""", attempts = 2)), outbox.pending())
        }

    @Test
    fun parkTakesTheRowOutOfPendingAndKeepsItWithItsReason() =
        runTest {
            outbox.enqueue(early)
            outbox.enqueue(late)

            outbox.park(early.id, "409 active_run")

            assertEquals(listOf(late), outbox.pending())
            assertEquals(listOf(ParkedEntry(early, "409 active_run")), outbox.parked())
        }

    @Test
    fun enqueueOfAParkedIdKeepsItParked() =
        runTest {
            outbox.enqueue(early)
            outbox.park(early.id, "403 Forbidden")

            outbox.enqueue(early.copy(payloadJson = """{"v":2}"""))

            assertEquals(emptyList(), outbox.pending())
            assertEquals(listOf(ParkedEntry(early.copy(payloadJson = """{"v":2}"""), "403 Forbidden")), outbox.parked())
        }

    @Test
    fun supersedeReplacesOnlyMatchedRowsAndKeepsTheRest() =
        runTest {
            outbox.enqueue(early)
            outbox.enqueue(late)
            val replacement = entry("c", OutboxKind.PatchPlan, "2026-12-08T18:00:09Z")

            assertTrue(outbox.supersede({ it.id == early.id }, replacement))

            assertEquals(listOf(late, replacement), outbox.pending())
        }

    @Test
    fun supersedeWithoutAMatchInsertsNothing() =
        runTest {
            outbox.enqueue(early)

            assertFalse(outbox.supersede({ it.id == LocalId("missing") }, late))

            assertEquals(listOf(early), outbox.pending())
        }

    @Test
    fun aFailingMatcherRollsBackTheWholeSupersede() =
        runTest {
            outbox.enqueue(early)
            outbox.enqueue(late)
            val replacement = entry("c", OutboxKind.PatchPlan, "2026-12-08T18:00:09Z")

            assertFailsWith<IllegalStateException> {
                outbox.supersede(
                    { row ->
                        if (row.id == early.id) error("process death") else false
                    },
                    replacement,
                )
            }

            // Room's transaction rolled the remove back: no row is lost without its replacement.
            assertEquals(listOf(early, late), outbox.pending())
        }

    private fun entry(
        id: String,
        kind: OutboxKind,
        at: String,
    ) = OutboxEntry(LocalId(id), kind, """{"id":"$id"}""", Instant.parse(at), attempts = 0)
}
