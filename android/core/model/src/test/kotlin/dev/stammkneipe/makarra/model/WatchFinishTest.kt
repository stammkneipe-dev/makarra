package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Finish from the watch, set bounds, and revisions (iOS #406 semantics on Android). */
class WatchFinishTest {
    private val t0: Instant = Instant.parse("2026-12-02T18:10:00Z")
    private val target1 = SetTarget(LocalId("e1"), LocalId("s1"))
    private val target2 = SetTarget(LocalId("e1"), LocalId("s2"))

    private fun set(
        target: SetTarget,
        warmup: Boolean = false,
    ) = WatchNextSet(target, "Bank", "Satz 1", 8, 50.0, warmup, cardio = false, timed = false, targetSeconds = null)

    private fun snapshot(
        workSetsDone: Int? = 0,
        finishing: Boolean? = null,
        revision: Long? = null,
        id: String = "app-1",
        first: WatchNextSet = set(target1),
    ) = WatchSnapshot(
        title = "Push",
        next = first,
        restEndsAt = null,
        setsDone = 0,
        setsTotal = 2,
        clientRequestId = id,
        recorder = HealthRecorder.Phone,
        steps = listOf(WatchStep(first, AfterSet.Rest(0)), WatchStep(set(target2), AfterSet.Rest(0))),
        applied = emptyList(),
        stopwatch = null,
        heartRateBpm = null,
        ended = null,
        workSetsDone = workSetsDone,
        finishing = finishing,
        revision = revision,
    )

    private fun finish(
        id: String,
        at: Instant,
        workout: String = "app-1",
    ) = WatchCommand(id, at, WatchCommand.Action.Finish(workout))

    @Test
    fun finishCommandRoundTrips() {
        val commands = listOf(finish("c1", t0))
        assertEquals(commands, WatchWire.decodeCommands(WatchWire.encodeCommands(commands)))
    }

    @Test
    fun anUnknownActionIsSkippedAndTheRestOfTheBatchStillDecodes() {
        val skip = WatchCommand("c1", t0, WatchCommand.Action.SkipRest)
        val known = WatchWire.encodeCommands(listOf(skip)).decodeToString()
        val unknown = """{"id":"c0","sentAt":"2026-12-02T18:10:00Z","action":{"type":"futureThing","x":1}}"""
        val batch = "[" + unknown + "," + known.removePrefix("[").removeSuffix("]") + "]"
        assertEquals(listOf("c1"), WatchWire.decodeCommands(batch.encodeToByteArray()).map { it.id })
    }

    @Test
    fun aSnapshotFromAnOlderPhoneDecodesWithoutTheFinishFields() {
        val old = snapshot(workSetsDone = null)
        val json = WatchWire.encodeContext(WatchContext.Workout(old)).decodeToString()
        val stripped =
            json
                .replace(",\"workSetsDone\":null", "")
                .replace(",\"finishing\":null", "")
                .replace(",\"finishFailed\":null", "")
                .replace(",\"revision\":null", "")
        val decoded = assertIs<WatchContext.Workout>(WatchWire.decodeContext(stripped.encodeToByteArray()))
        assertNull(decoded.snapshot.workSetsDone)
        assertFalse(WatchFinishRules.supported(decoded.snapshot))
    }

    @Test
    fun setLimitsMatchTheWorker() {
        assertEquals(1, WatchSetLimits.reps(0))
        assertEquals(100, WatchSetLimits.reps(101))
        assertEquals(0.0, WatchSetLimits.weightKg(-2.5))
        assertEquals(500.0, WatchSetLimits.weightKg(500.4))
        assertEquals(61.25, WatchSetLimits.weightKg(61.25))
        assertEquals(62.5, WatchSetLimits.weightKg(62.499999))
    }

    @Test
    fun playingCountsWorkSetsButNotWarmups() {
        val warm = snapshot(workSetsDone = 0, first = set(target1, warmup = true))
        val afterWarmup = warm.playing(listOf(WatchCommand("c1", t0, WatchCommand.Action.Complete(target1, 8, 50.0))))
        assertEquals(0, afterWarmup.workSetsDone)
        val afterWork =
            afterWarmup.playing(listOf(WatchCommand("c2", t0, WatchCommand.Action.Complete(target2, 8, 50.0))))
        assertEquals(1, afterWork.workSetsDone)
        // An older phone writes no count; playing keeps it absent.
        val old = snapshot(workSetsDone = null)
        val done = WatchCommand("c1", t0, WatchCommand.Action.Complete(target1, 8, 50.0))
        assertNull(old.playing(listOf(done)).workSetsDone)
    }

    @Test
    fun aFinishNeedsADoneWorkSetAndNoRunningSave() {
        assertFalse(WatchFinishRules.canFinish(snapshot(workSetsDone = 0), saving = false))
        assertFalse(WatchFinishRules.canFinish(snapshot(workSetsDone = null), saving = false))
        assertTrue(WatchFinishRules.canFinish(snapshot(workSetsDone = 1), saving = false))
        assertFalse(WatchFinishRules.canFinish(snapshot(workSetsDone = 1), saving = true))
    }

    @Test
    fun savingHoldsForThirtySecondsAfterTheFinishOrThePhonesFinishing() {
        val shown = snapshot(workSetsDone = 1)
        val pending = listOf(finish("f1", t0))
        assertTrue(WatchFinishRules.saving(shown, pending, null, t0.plusSeconds(29)))
        assertFalse(WatchFinishRules.saving(shown, pending, null, t0.plusSeconds(30)))
        assertFalse(WatchFinishRules.saving(shown, listOf(finish("f1", t0, workout = "app-0")), null, t0))
        assertTrue(WatchFinishRules.saving(shown, emptyList(), t0, t0.plusSeconds(10)))
        assertFalse(WatchFinishRules.saving(shown, emptyList(), t0, t0.plusSeconds(31)))
    }

    @Test
    fun finishingSinceStartsOnceAndClearsWhenThePhoneStops() {
        val since = WatchFinishRules.finishingSince(null, snapshot(finishing = true), t0)
        assertEquals(t0, since)
        assertEquals(t0, WatchFinishRules.finishingSince(since, snapshot(finishing = true), t0.plusSeconds(5)))
        assertNull(WatchFinishRules.finishingSince(since, snapshot(finishing = null), t0.plusSeconds(6)))
    }

    @Test
    fun anOlderRevisionOfTheSameWorkoutIsStale() {
        val newer = WatchContext.Workout(snapshot(revision = 10))
        assertTrue(WatchRevisionRules.isStale(newer, WatchContext.Workout(snapshot(revision = 9))))
        assertFalse(WatchRevisionRules.isStale(newer, WatchContext.Workout(snapshot(revision = 11))))
        assertFalse(WatchRevisionRules.isStale(newer, WatchContext.Workout(snapshot(revision = 1, id = "app-2"))))
        assertFalse(WatchRevisionRules.isStale(newer, WatchContext.Workout(snapshot(revision = null))))
        assertFalse(WatchRevisionRules.isStale(newer, WatchContext.Idle))
    }
}
