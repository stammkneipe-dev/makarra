package dev.stammkneipe.makarra.wear

import dev.stammkneipe.makarra.model.AfterSet
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.SetTarget
import dev.stammkneipe.makarra.model.WatchCommand
import dev.stammkneipe.makarra.model.WatchContext
import dev.stammkneipe.makarra.model.WatchEnding
import dev.stammkneipe.makarra.model.WatchNextSet
import dev.stammkneipe.makarra.model.WatchSnapshot
import dev.stammkneipe.makarra.model.WatchStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The watch side of the finish and the rotary edit: outbox order, revision, and what shows. */
class WatchFinishOutboxTest {
    private val t0: Instant = Instant.parse("2026-12-02T18:10:00Z")
    private val target = SetTarget(LocalId("e1"), LocalId("s1"))
    private val other = SetTarget(LocalId("e1"), LocalId("s2"))

    private fun edit(
        id: String,
        at: SetTarget = target,
        reps: Int = 8,
    ) = WatchCommand(id, t0, WatchCommand.Action.Edit(at, reps, 50.0))

    private fun finish(
        id: String,
        sentAt: Instant = t0,
    ) = WatchCommand(id, sentAt, WatchCommand.Action.Finish("app-1"))

    private fun snapshot(
        revision: Long? = null,
        workSetsDone: Int? = 1,
        finishing: Boolean? = null,
        finishFailed: Boolean? = null,
        applied: List<String> = emptyList(),
    ): WatchSnapshot {
        val next = WatchNextSet(target, "Bank", "Satz 1", 8, 50.0, false, false, false, null)
        return WatchSnapshot(
            title = "Push",
            next = next,
            restEndsAt = null,
            setsDone = 1,
            setsTotal = 2,
            clientRequestId = "app-1",
            recorder = HealthRecorder.Off,
            steps = listOf(WatchStep(next, AfterSet.Rest(90))),
            applied = applied,
            stopwatch = null,
            heartRateBpm = null,
            ended = null,
            workSetsDone = workSetsDone,
            finishing = finishing,
            finishFailed = finishFailed,
            revision = revision,
        )
    }

    @Test
    fun aNewerEditOfTheSameSetReplacesTheOlderOne() {
        val outbox = WatchOutbox()
        outbox.enqueue(edit("e1", reps = 9))
        outbox.enqueue(edit("e2", at = other))
        outbox.enqueue(edit("e3", reps = 10))
        assertEquals(listOf("e2", "e3"), outbox.pending().map { it.id })

        outbox.enqueue(WatchCommand("c1", t0, WatchCommand.Action.Complete(target, 10, 50.0)))
        assertEquals(listOf("e2", "c1"), outbox.pending().map { it.id })
    }

    @Test
    fun aRetriedFinishKeepsOneFinishQueued() {
        val outbox = WatchOutbox()
        outbox.enqueue(finish("f1"))
        outbox.enqueue(finish("f2", t0.plusSeconds(40)))
        assertEquals(listOf("f2"), outbox.pending().map { it.id })
    }

    @Test
    fun anEndedOrIdleContextDropsAPendingFinishOnly() {
        val outbox = WatchOutbox()
        outbox.enqueue(edit("e1"))
        outbox.enqueue(finish("f1"))
        outbox.applyContext(WatchContext.Ended(WatchEnding.Saved(t0)))
        assertEquals(listOf("e1"), outbox.pending().map { it.id })
    }

    @Test
    fun anOlderRevisionOfTheSameWorkoutIsIgnored() {
        val outbox = WatchOutbox()
        outbox.enqueue(edit("e1"))
        val newer = WatchContext.Workout(snapshot(revision = 20))
        outbox.applyContext(newer)
        outbox.applyContext(WatchContext.Workout(snapshot(revision = 19, applied = listOf("e1"))))
        assertEquals(newer, outbox.latestContext())
        assertEquals(listOf("e1"), outbox.pending().map { it.id })
    }

    @Test
    fun aSentFinishShowsTheSaveUntilItsWindowRunsOut() {
        val shown = snapshot()
        val pending = listOf(finish("f1"))
        val saving = FinishUi.of(shown, shown, pending, null, t0.plusSeconds(5))
        assertTrue(saving.saving)
        assertFalse(saving.canFinish)
        val timedOut = FinishUi.of(shown, shown, pending, null, t0.plusSeconds(31))
        assertFalse(timedOut.saving)
        assertTrue(timedOut.canFinish)
    }

    @Test
    fun aFailedSaveShowsTheBannerAndOffersTheRetry() {
        val failed = snapshot(finishFailed = true)
        val ui = FinishUi.of(failed, failed, emptyList(), null, t0)
        assertTrue(ui.failed)
        assertTrue(ui.canFinish)
    }

    @Test
    fun anOlderPhoneOffersNoFinish() {
        val old = snapshot(workSetsDone = null)
        val ui = FinishUi.of(old, old, emptyList(), null, t0)
        assertFalse(ui.supported)
        assertFalse(ui.canFinish)
    }
}
