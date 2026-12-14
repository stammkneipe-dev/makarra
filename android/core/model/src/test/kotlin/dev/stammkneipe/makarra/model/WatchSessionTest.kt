package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The recorder negotiation and watch binding of issue #169, pure: ack, stale, throttle, playing. */
class WatchSessionTest {
    private val t0: Instant = Instant.parse("2026-12-02T18:10:00Z")
    private val exerciseId = LocalId("e1")
    private val firstSet = LocalId("s1")
    private val secondSet = LocalId("s2")
    private val target1 = SetTarget(exerciseId, firstSet)
    private val target2 = SetTarget(exerciseId, secondSet)

    private fun draft(recorder: HealthRecorder = HealthRecorder.Phone) =
        WorkoutDraft(
            clientRequestId = "app-1",
            planId = null,
            title = "Push",
            performedOn = CalendarDate("2026-12-02"),
            exercises = emptyList(),
            rest = RestState.Idle,
            startedAt = t0,
            recorder = recorder,
            stopwatch = null,
        )

    private fun snapshot(
        id: String = "app-1",
        recorder: HealthRecorder = HealthRecorder.Watch,
        steps: List<WatchStep> = emptyList(),
        next: WatchNextSet? = null,
        restEndsAt: Instant? = null,
    ) = WatchSnapshot(
        title = "Push",
        next = next,
        restEndsAt = restEndsAt,
        setsDone = 0,
        setsTotal = steps.size,
        clientRequestId = id,
        recorder = recorder,
        steps = steps,
        applied = emptyList(),
        stopwatch = null,
        heartRateBpm = null,
        ended = null,
    )

    @Test
    fun matchingStartedAckConfirmsTheWatch() {
        val decision = WatchRecorderRules.ackDecision(draft(), WatchAck("app-1", started = true, t0))
        assertEquals(WatchAckDecision.Confirm("app-1"), decision)
    }

    @Test
    fun ackForAnotherWorkoutIsIgnored() {
        val decision = WatchRecorderRules.ackDecision(draft(), WatchAck("app-2", started = true, t0))
        assertEquals(WatchAckDecision.Ignore, decision)
        assertEquals(WatchAckDecision.Ignore, WatchRecorderRules.ackDecision(null, WatchAck("app-1", true, t0)))
    }

    @Test
    fun refusedAckFallsBackToThePhoneAtOnce() {
        val decision = WatchRecorderRules.ackDecision(draft(), WatchAck("app-1", started = false, t0))
        assertEquals(WatchAckDecision.FallbackPhone("app-1"), decision)
    }

    @Test
    fun bindingStartsOnlyOnWatchSnapshots() {
        assertEquals(
            WatchBindingDecision.Start("app-1"),
            WatchBindingRules.decide(null, WatchContext.Workout(snapshot())),
        )
        assertEquals(WatchBindingDecision.Keep, WatchBindingRules.decide("app-1", WatchContext.Workout(snapshot())))
        assertEquals(
            WatchBindingDecision.End("app-1"),
            WatchBindingRules.decide(
                "app-1",
                WatchContext.Workout(snapshot(recorder = HealthRecorder.Phone)),
            ),
        )
        assertEquals(
            WatchBindingDecision.End("app-1"),
            WatchBindingRules.decide("app-1", WatchContext.Workout(snapshot(recorder = HealthRecorder.Off))),
        )
        assertEquals(WatchBindingDecision.Keep, WatchBindingRules.decide(null, WatchContext.Idle))
    }

    @Test
    fun aNewWorkoutReplacesTheBoundOne() {
        assertEquals(
            WatchBindingDecision.Replace("app-2"),
            WatchBindingRules.decide("app-1", WatchContext.Workout(snapshot(id = "app-2"))),
        )
    }

    @Test
    fun idleAndEndedEndTheBoundExercise() {
        assertEquals(WatchBindingDecision.End("app-1"), WatchBindingRules.decide("app-1", WatchContext.Idle))
        assertEquals(
            WatchBindingDecision.End("app-1"),
            WatchBindingRules.decide("app-1", WatchContext.Ended(WatchEnding.Saved(t0))),
        )
    }

    @Test
    fun staleAfterSixtySecondsWithoutASnapshot() {
        assertFalse(WatchRecorderRules.isStale(t0, null, t0.plusSeconds(60)))
        assertTrue(WatchRecorderRules.isStale(t0, null, t0.plusSeconds(61)))
        assertFalse(WatchRecorderRules.isStale(null, null, t0.plusSeconds(3600)))
    }

    @Test
    fun aBoundExerciseIsNotStaleDuringAQuietRest() {
        // Once a snapshot bound the exercise, no later quiet stretch ends it (issue #169 step 2
        // is the initial window; a rest publishes nothing for its whole length).
        assertFalse(WatchRecorderRules.isStale(t0, t0, t0.plusSeconds(3600)))
        assertFalse(WatchRecorderRules.isStale(t0, t0.plusSeconds(300), t0.plusSeconds(3900)))
    }

    @Test
    fun heartPublishesAtMostEveryFiveSeconds() {
        assertTrue(WatchRecorderRules.heartDue(null, t0))
        assertFalse(WatchRecorderRules.heartDue(t0, t0.plusSeconds(4)))
        assertTrue(WatchRecorderRules.heartDue(t0, t0.plusSeconds(5)))
    }

    @Test
    fun seriesKeepsOneSamplePerFiveSecondsAndStaysBounded() {
        val burst =
            listOf(
                HeartSample(t0, 100),
                HeartSample(t0.plusSeconds(1), 101),
                HeartSample(t0.plusSeconds(5), 102),
                HeartSample(t0.plusSeconds(9), 103),
                HeartSample(t0.plusSeconds(10), 104),
            )
        assertEquals(
            listOf(HeartSample(t0, 100), HeartSample(t0.plusSeconds(5), 102), HeartSample(t0.plusSeconds(10), 104)),
            WatchRecorderRules.boundedSeries(burst),
        )
        val long =
            (0..WatchRecorderRules.MAX_HEART_SAMPLES).map { HeartSample(t0.plusSeconds(it * 5L), 100) }
        val bounded = WatchRecorderRules.boundedSeries(long)
        assertEquals(WatchRecorderRules.MAX_HEART_SAMPLES, bounded.size)
        assertEquals(HeartSample(t0.plusSeconds(5), 100), bounded.first())
    }

    private fun nextSet(
        target: SetTarget,
        timed: Boolean = false,
    ) = WatchNextSet(
        target,
        "Bank",
        "Satz 1",
        8,
        50.0,
        warmup = false,
        cardio = false,
        timed = timed,
        targetSeconds = 30,
    )

    @Test
    fun playingCompletesAlongTheStepsAndStartsTheRest() {
        val base =
            snapshot(
                steps =
                    listOf(
                        WatchStep(nextSet(target1), AfterSet.Rest(90)),
                        WatchStep(nextSet(target2), AfterSet.Next),
                    ),
                next = nextSet(target1),
            )
        val played =
            base.playing(listOf(WatchCommand("c1", t0, WatchCommand.Action.Complete(target1, 8, 50.0))))
        assertEquals(target2, played.next?.target)
        assertEquals(t0.plusSeconds(90), played.restEndsAt)
        assertEquals(1, played.setsDone)
        assertEquals(1, played.steps.size)
    }

    @Test
    fun playingStartsAStopwatchOnTheFirstTapOfATimedSet() {
        val base =
            snapshot(
                steps = listOf(WatchStep(nextSet(target1, timed = true), AfterSet.Rest(60))),
                next = nextSet(target1, timed = true),
            )
        val started = base.playing(listOf(WatchCommand("c1", t0, WatchCommand.Action.Complete(target1, 1, null))))
        assertEquals(t0, started.stopwatch?.startedAt)
        assertEquals(target1, started.next?.target)
        assertNull(started.restEndsAt)
        val stopped =
            started.playing(
                listOf(WatchCommand("c2", t0.plusSeconds(30), WatchCommand.Action.Complete(target1, 1, null))),
            )
        assertNull(stopped.stopwatch)
        assertEquals(t0.plusSeconds(30).plusSeconds(60), stopped.restEndsAt)
        assertNull(stopped.next)
    }

    @Test
    fun playingEditsOnlyTheShownSetAndSkipsRest() {
        val base =
            snapshot(
                steps = listOf(WatchStep(nextSet(target1), AfterSet.Rest(90))),
                next = nextSet(target1),
                restEndsAt = t0.plusSeconds(90),
            )
        val edited =
            base.playing(
                listOf(
                    WatchCommand("c1", t0, WatchCommand.Action.Edit(target2, 3, 1.0)),
                    WatchCommand("c2", t0, WatchCommand.Action.Edit(target1, 12, 60.0)),
                ),
            )
        assertEquals(12, edited.next?.reps)
        assertEquals(60.0, edited.next?.weightKg)
        val skipped = edited.playing(listOf(WatchCommand("c3", t0, WatchCommand.Action.SkipRest)))
        assertNull(skipped.restEndsAt)
    }
}
