package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** Removing open sets and carrying a performed set forward to its equal-target sets. */
class SetManagementTest {
    private val at = Instant.parse("2026-12-02T18:00:00Z")
    private val flow = DefaultWatchFlow
    private val reducer = DefaultWorkoutReducer()

    private fun remove(
        draft: WorkoutDraft,
        exercise: Int = 0,
        set: Int = 0,
    ) = reduce(draft, WorkoutCommand.RemoveSet(draft.exercises[exercise].id, draft.exercises[exercise].sets[set].id))

    private fun edit(
        draft: WorkoutDraft,
        set: Int,
        reps: Int,
        weightKg: Double?,
        exercise: Int = 0,
    ) = reduce(
        draft,
        WorkoutCommand.EditSet(draft.exercises[exercise].id, draft.exercises[exercise].sets[set].id, reps, weightKg),
    )

    private fun toggle(
        draft: WorkoutDraft,
        set: Int,
        exercise: Int = 0,
    ) = reduce(draft, WorkoutCommand.ToggleSet(draft.exercises[exercise].id, draft.exercises[exercise].sets[set].id))

    private fun complete(
        draft: WorkoutDraft,
        reps: Int,
        weightKg: Double?,
        set: Int = 0,
        exercise: Int = 0,
    ) = reduce(
        draft,
        WorkoutCommand.CompleteSet(
            draft.exercises[exercise].id,
            draft.exercises[exercise].sets[set].id,
            reps,
            weightKg,
        ),
    )

    private fun reduce(
        draft: WorkoutDraft,
        command: WorkoutCommand,
    ): WorkoutDraft = reducer.reduce(draft, command, at).draft

    private fun threeAt(
        reps: Int = 8,
        weightKg: Double? = 70.0,
    ) = draftOf(
        lift(
            null,
            work(reps = reps, weightKg = weightKg),
            work(reps = reps, weightKg = weightKg),
            work(reps = reps, weightKg = weightKg),
        ),
    )

    @Test
    fun removeDropsOneOpenSetAndKeepsOrderAndOtherExercises() {
        val first = work()
        val second = work()
        val third = work()
        val other = lift(null, work())
        val draft = draftOf(lift(null, first, second, third), other)

        val result = remove(draft, exercise = 0, set = 1)

        assertEquals(listOf(first.id, third.id), result.exercises[0].sets.map { it.id })
        assertEquals(other, result.exercises[1])
    }

    @Test
    fun aDoneSetIsKept() {
        val draft = draftOf(lift(null, work(done = true), work()))
        assertSame(draft, remove(draft))
    }

    @Test
    fun theLastSetOfAnExerciseIsKept() {
        val draft = draftOf(lift(null, work()))
        assertSame(draft, remove(draft))
    }

    @Test
    fun removingTheStopwatchSetClearsItAndKeepsRest() {
        val stop = work()
        val draft = draftOf(lift(null, stop, work()))
        val resting = RestState.Running(at.plusSeconds(90), 90)
        val running =
            draft.copy(
                rest = resting,
                stopwatch = Stopwatch(draft.exercises[0].id, stop.id, at, targetSeconds = 30, cued = false),
            )

        val result = remove(running)

        assertNull(result.stopwatch)
        assertEquals(resting, result.rest)
    }

    @Test
    fun removingAnotherSetKeepsTheStopwatch() {
        val stop = work()
        val other = work()
        val draft = draftOf(lift(null, stop, other))
        val running =
            draft.copy(stopwatch = Stopwatch(draft.exercises[0].id, stop.id, at, targetSeconds = 30, cued = false))

        val result = remove(running, set = 1)

        assertEquals(stop.id, result.stopwatch?.setId)
    }

    @Test
    fun removingASetKeepsTheSupersetAndItsRounds() {
        val draft = draftOf(lift(1, work(), work()), lift(1, work()))

        val result = remove(draft, exercise = 0, set = 0)

        assertEquals(listOf(1, 1), result.exercises.map { it.superset })
        assertEquals(SetPath(0, 0), flow.nextOpenSet(result.exercises))
        assertEquals("A1", flow.label(SetPath(0, 0), result.exercises))
    }

    @Test
    fun theWatchSnapshotDropsTheRemovedSet() {
        val kept = work()
        val draft = draftOf(lift(null, work(), kept))

        val snapshot = flow.snapshot(remove(draft, set = 0), applied = emptyList(), heartRateBpm = null)

        assertEquals(1, snapshot.setsTotal)
        assertEquals(kept.id, snapshot.next?.target?.setId)
    }

    @Test
    fun anEditedSetCarriesItsResultToEqualTargets() {
        val edited = edit(threeAt(), set = 0, reps = 10, weightKg = 73.0)

        val result = toggle(edited, set = 0)
        val next = result.exercises[0].sets.drop(1)

        assertEquals(listOf(10, 10), next.map { it.reps })
        assertEquals(listOf(73.0, 73.0), next.map { it.weightKg })
    }

    @Test
    fun aSetCompletedFromTheWatchCarriesToo() {
        val result = complete(threeAt(), reps = 10, weightKg = 73.0)
        val next = result.exercises[0].sets.drop(1)

        assertEquals(listOf(10, 10), next.map { it.reps })
        assertEquals(listOf(73.0, 73.0), next.map { it.weightKg })
    }

    @Test
    fun theWatchShowsTheCarriedValues() {
        val carried = complete(threeAt(), reps = 10, weightKg = 73.0)

        val snapshot = flow.snapshot(carried, applied = emptyList(), heartRateBpm = null)

        assertEquals(10, snapshot.next?.reps)
        assertEquals(73.0, snapshot.next?.weightKg)
    }

    @Test
    fun aWorseSetDoesNotCarry() {
        val draft = threeAt()

        val performed = complete(draft, reps = 6, weightKg = 65.0)
        assertEquals(draft.exercises[0].sets.drop(1), performed.exercises[0].sets.drop(1))
    }

    @Test
    fun aMixedSetDoesNotCarry() {
        val result = complete(threeAt(), reps = 10, weightKg = 65.0)
        val next = result.exercises[0].sets.drop(1)

        assertEquals(listOf(8, 8), next.map { it.reps })
        assertEquals(listOf(70.0, 70.0), next.map { it.weightKg })
    }

    @Test
    fun aDifferentTargetStopsTheRun() {
        val draft =
            draftOf(
                lift(
                    null,
                    work(reps = 8, weightKg = 70.0),
                    work(reps = 8, weightKg = 75.0),
                    work(reps = 8, weightKg = 70.0),
                ),
            )

        val result = complete(draft, reps = 10, weightKg = 73.0)
        val next = result.exercises[0].sets.drop(1)

        assertEquals(listOf(8, 8), next.map { it.reps })
        assertEquals(listOf(75.0, 70.0), next.map { it.weightKg })
    }

    @Test
    fun anIndividuallyEditedSetKeepsItsValues() {
        val edited = edit(threeAt(), set = 1, reps = 9, weightKg = 72.0)

        val result = complete(edited, reps = 10, weightKg = 73.0)

        assertEquals(9, result.exercises[0].sets[1].reps)
        assertEquals(72.0, result.exercises[0].sets[1].weightKg)
        // The edited target stops the run, so the third set keeps the program's target.
        assertEquals(8, result.exercises[0].sets[2].reps)
    }

    @Test
    fun warmupsAndDropSetsStay() {
        val source = work(reps = 8, weightKg = 70.0)
        val warmup = warm()
        val drop = work(reps = 8, weightKg = 70.0).copy(setType = SetType.Drop)
        val draft = draftOf(lift(null, source, warmup, drop, work(reps = 8, weightKg = 70.0)))

        val result = complete(draft, reps = 10, weightKg = 73.0)

        assertEquals(10, result.exercises[0].sets[1].reps)
        assertEquals(20.0, result.exercises[0].sets[1].weightKg)
        assertEquals(8, result.exercises[0].sets[2].reps)
        assertEquals(70.0, result.exercises[0].sets[2].weightKg)
        assertEquals(8, result.exercises[0].sets[3].reps)
    }

    @Test
    fun anotherExerciseIsNotChanged() {
        val other = lift(null, work(reps = 8, weightKg = 70.0))
        val draft = draftOf(lift(null, work(reps = 8, weightKg = 70.0), work(reps = 8, weightKg = 70.0)), other)

        val result = complete(draft, reps = 10, weightKg = 73.0)

        assertEquals(other, result.exercises[1])
    }

    @Test
    fun thePlanIdStays() {
        val draft =
            draftOf(
                lift(null, work(reps = 8, weightKg = 70.0), work(reps = 8, weightKg = 70.0)),
                planId = "plan-1",
            )

        assertEquals("plan-1", complete(draft, reps = 10, weightKg = 73.0).planId)
    }
}
