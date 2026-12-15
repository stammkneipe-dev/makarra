package dev.stammkneipe.makarra.wear

import dev.stammkneipe.makarra.model.AfterSet
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.SetTarget
import dev.stammkneipe.makarra.model.WatchCommand
import dev.stammkneipe.makarra.model.WatchContext
import dev.stammkneipe.makarra.model.WatchNextSet
import dev.stammkneipe.makarra.model.WatchSnapshot
import dev.stammkneipe.makarra.model.WatchStep
import dev.stammkneipe.makarra.model.WatchWire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The watch outbox (issue #168): ordered, durable, dropped only when the phone confirms. */
class WatchOutboxTest {
    private val at: Instant = Instant.parse("2026-12-02T18:10:00Z")
    private val target = SetTarget(LocalId("e1"), LocalId("s1"))

    private fun command(id: String) = WatchCommand(id, at, WatchCommand.Action.Complete(target, 8, 50.0))

    @Test
    fun enqueueKeepsListOrderAndSyncsTheWholeList() {
        val synced = mutableListOf<List<WatchCommand>>()
        val outbox = WatchOutbox(onChange = { synced.add(it) })

        outbox.enqueue(command("c1"))
        outbox.enqueue(command("c2"))

        assertEquals(listOf("c1", "c2"), outbox.pending().map { it.id })
        assertEquals(
            listOf(listOf("c1"), listOf("c1", "c2")),
            synced.map { list -> list.map { it.id } },
        )
    }

    @Test
    fun enqueueOfAPendingIdKeepsItOnce() {
        val outbox = WatchOutbox()
        outbox.enqueue(command("c1"))
        outbox.enqueue(command("c1"))
        assertEquals(listOf("c1"), outbox.pending().map { it.id })
    }

    @Test
    fun dropAppliedRemovesOnlyTheConfirmedIds() {
        val synced = mutableListOf<List<WatchCommand>>()
        val outbox = WatchOutbox(onChange = { synced.add(it) })
        outbox.enqueue(command("c1"))
        outbox.enqueue(command("c2"))
        outbox.enqueue(command("c3"))

        outbox.dropApplied(listOf("c1", "c3", "unknown"))

        assertEquals(listOf("c2"), outbox.pending().map { it.id })
        assertEquals(listOf("c2"), synced.last().map { it.id })
    }

    @Test
    fun dropAppliedWithoutEffectSyncsNothing() {
        val synced = mutableListOf<List<WatchCommand>>()
        val outbox = WatchOutbox(onChange = { synced.add(it) })
        outbox.enqueue(command("c1"))
        val calls = synced.size

        outbox.dropApplied(emptyList())
        outbox.dropApplied(listOf("unknown"))

        assertEquals(calls, synced.size)
        assertEquals(listOf("c1"), outbox.pending().map { it.id })
    }

    @Test
    fun pendingSurvivesALocalReload() {
        val store = WatchOutbox.MemoryStore()
        WatchOutbox(store).enqueue(command("c1"))

        val reopened = WatchOutbox(store)
        assertEquals(listOf("c1"), reopened.pending().map { it.id })
    }

    private fun context(applied: List<String>) =
        WatchContext.Workout(
            WatchSnapshot(
                title = "Push",
                next = WatchNextSet(target, "Bank", "Satz 1", 8, 50.0, false, false, false, null),
                restEndsAt = null,
                setsDone = 1,
                setsTotal = 2,
                clientRequestId = "app-1",
                recorder = HealthRecorder.Off,
                steps =
                    listOf(
                        WatchStep(
                            WatchNextSet(target, "Bank", "Satz 1", 8, 50.0, false, false, false, null),
                            AfterSet.Rest(90),
                        ),
                    ),
                applied = applied,
                stopwatch = null,
                heartRateBpm = null,
                ended = null,
            ),
        )

    @Test
    fun receivedSnapshotDropsAppliedAndIsRemembered() {
        val outbox = WatchOutbox()
        outbox.enqueue(command("c1"))
        outbox.enqueue(command("c2"))
        val received = context(listOf("c1"))

        outbox.applyContext(received)

        assertEquals(listOf("c2"), outbox.pending().map { it.id })
        assertEquals(received, outbox.latestContext())
    }

    @Test
    fun receivedSnapshotBytesReachDropApplied() {
        val outbox = WatchOutbox()
        outbox.enqueue(command("c1"))
        outbox.enqueue(command("c2"))

        assertTrue(outbox.applySnapshotBytes(WatchWire.encodeContext(context(listOf("c1", "c2")))))
        assertEquals(emptyList<String>(), outbox.pending().map { it.id })

        // Idle carries no confirmations but is still the latest context.
        assertTrue(outbox.applySnapshotBytes(WatchWire.encodeContext(WatchContext.Idle)))
        assertEquals(WatchContext.Idle, outbox.latestContext())
    }

    @Test
    fun malformedReceivedBytesChangeNothing() {
        val outbox = WatchOutbox()
        outbox.enqueue(command("c1"))
        val before = outbox.latestContext()

        assertFalse(outbox.applySnapshotBytes(byteArrayOf(9, 9, 9)))

        assertEquals(listOf("c1"), outbox.pending().map { it.id })
        assertEquals(before, outbox.latestContext())
    }

    @OptIn(ExperimentalCoroutinesApi::class) // runCurrent / advanceUntilIdle are still marked experimental.
    @Test
    fun rapidChangesConflateToTheNewestList() =
        runTest {
            val synced = mutableListOf<List<String>>()
            val gate = CompletableDeferred<Unit>()
            var first = true
            val sync =
                ConflatedSync(CoroutineScope(coroutineContext + SupervisorJob()), sync = { commands ->
                    synced.add(commands.map { it.id })
                    if (first) {
                        first = false
                        gate.await()
                    }
                })

            sync.submit(listOf(command("c1")))
            runCurrent()
            // Two newer lists land while the first sync is still running.
            sync.submit(listOf(command("c1"), command("c2")))
            sync.submit(listOf(command("c1"), command("c2"), command("c3")))
            gate.complete(Unit)
            advanceUntilIdle()

            // The middle list is never published; the newest is the last write.
            assertEquals(listOf(listOf("c1"), listOf("c1", "c2", "c3")), synced)
        }

    @Test
    fun pendingIsACopy() {
        val outbox = WatchOutbox()
        outbox.enqueue(command("c1"))
        outbox.pending().toMutableList().clear()
        assertEquals(listOf("c1"), outbox.pending().map { it.id })
    }

    @OptIn(ExperimentalCoroutinesApi::class) // advanceTimeBy is still marked experimental.
    @Test
    fun failedSyncRetriesItselfWithBackoff() =
        runTest {
            val synced = mutableListOf<List<String>>()
            var attempts = 0
            val sync =
                ConflatedSync(CoroutineScope(coroutineContext + SupervisorJob()), sync = { commands ->
                    attempts++
                    if (attempts == 1) error("Play Services unavailable")
                    synced.add(commands.map { it.id })
                })

            sync.submit(listOf(command("c1")))
            runCurrent()
            // The failed list is kept and waits for its own retry, not the next change.
            assertEquals(emptyList<List<String>>(), synced)

            advanceTimeBy(ConflatedSync.RETRY_BASE_MILLIS)
            runCurrent()

            assertEquals(listOf(listOf("c1")), synced)
        }

    @OptIn(ExperimentalCoroutinesApi::class) // advanceTimeBy is still marked experimental.
    @Test
    fun aNewerListReplacesTheRetriedOne() =
        runTest {
            val synced = mutableListOf<List<String>>()
            var attempts = 0
            val sync =
                ConflatedSync(CoroutineScope(coroutineContext + SupervisorJob()), sync = { commands ->
                    attempts++
                    if (attempts == 1) error("offline")
                    synced.add(commands.map { it.id })
                })

            sync.submit(listOf(command("c1")))
            runCurrent()
            sync.submit(listOf(command("c1"), command("c2")))
            advanceTimeBy(ConflatedSync.RETRY_BASE_MILLIS)
            runCurrent()

            // The retry publishes the newest list once; the failed one does not follow it.
            assertEquals(listOf(listOf("c1", "c2")), synced)
        }

    @Test
    fun retryBackoffDoublesAndIsCapped() {
        assertEquals(
            listOf(1_000L, 2_000L, 4_000L, 8_000L, 60_000L),
            listOf(1, 2, 3, 4, 8).map(ConflatedSync::retryDelayMillis),
        )
    }
}
