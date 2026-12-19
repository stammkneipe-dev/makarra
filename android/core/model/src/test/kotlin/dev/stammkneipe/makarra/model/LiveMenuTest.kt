package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Live exercise menu edits: add work/warm-up set, rest, copy previous, and ordering. */
class LiveMenuTest {
    private var counter = 0
    private val reducer = DefaultWorkoutReducer(newId = { LocalId("new-${counter++}") })

    private fun exerciseWith(vararg sets: DraftSet) = lift(null, *sets)

    @Test
    fun addWorkSetCopiesTheLastWorkSetAndStaysOpen() {
        val draft =
            draftOf(
                exerciseWith(
                    work(done = true, reps = 8, weightKg = 60.0, rest = 120),
                    work(reps = 6, weightKg = 62.5, rest = 90),
                ),
            )
        val exercise = draft.exercises[0]

        val added =
            reducer
                .addWorkSet(draft, exercise.id)
                .exercises[0]
                .sets
                .last()

        assertEquals(6, added.reps)
        assertEquals(62.5, added.weightKg)
        assertEquals(90, added.restSeconds)
        assertFalse(added.done)
        assertFalse(added.warmup)
        assertNull(added.holdSeconds)
        assertNotEquals(exercise.sets.last().id, added.id)
    }

    @Test
    fun addWorkSetOnAFreshExerciseStartsEightRepsBodyweight() {
        val draft = draftOf(exerciseWith(work(reps = 8, weightKg = null)))
        val added =
            reducer
                .addWorkSet(draft, draft.exercises[0].id)
                .exercises[0]
                .sets
                .last()
        assertEquals(8, added.reps)
        assertNull(added.weightKg)
        assertEquals(90, added.restSeconds)
    }

    @Test
    fun addWorkSetOnATimedExerciseCopiesHoldAndWeight() {
        val hold = hold(seconds = 45, rest = 75).copy(weightKg = 10.0)
        val draft = draftOf(exerciseWith(hold))
        val added =
            reducer
                .addWorkSet(draft, draft.exercises[0].id)
                .exercises[0]
                .sets
                .last()
        assertEquals(1, added.reps)
        assertEquals(45, added.holdSeconds)
        assertEquals(10.0, added.weightKg)
        assertEquals(75, added.restSeconds)
        assertNull(added.cardio)
    }

    @Test
    fun addWorkSetRefusesCardioAndTheServerCap() {
        val cardio = draftOf(rower())
        assertSame(cardio, reducer.addWorkSet(cardio, cardio.exercises[0].id))
        val full = draftOf(lift(null, *Array(MAX_WORK_SETS) { work() }))
        assertSame(full, reducer.addWorkSet(full, full.exercises[0].id))
    }

    @Test
    fun addWarmupSetGoesAfterTheLastWarmupWithTheEmptyBar() {
        val done = warm(done = true)
        val draft = draftOf(lift(null, done, warm(), work(reps = 5, weightKg = 100.0)))
        val sets = reducer.addWarmupSet(draft, draft.exercises[0].id).exercises[0].sets
        assertEquals(listOf(true, true, true, false), sets.map { it.warmup })
        val added = sets[2]
        assertEquals(10, added.reps)
        assertEquals(20.0, added.weightKg)
        assertEquals(60, added.restSeconds)
        assertFalse(added.done)
    }

    @Test
    fun addWarmupSetCopiesTheLastWarmupAndStartsAtTheTopWithoutOne() {
        val draft = draftOf(lift(null, warm().copy(reps = 8, weightKg = 30.0), work()))
        val copied = reducer.addWarmupSet(draft, draft.exercises[0].id).exercises[0].sets
        assertEquals(listOf(8, 8), copied.take(2).map { it.reps })
        assertEquals(listOf(30.0, 30.0), copied.take(2).map { it.weightKg })

        val none = draftOf(lift(null, work()))
        val inserted = reducer.addWarmupSet(none, none.exercises[0].id).exercises[0].sets
        assertTrue(inserted.first().warmup)
        assertEquals(10, inserted.first().reps)
        assertEquals(20.0, inserted.first().weightKg)
    }

    @Test
    fun addWarmupSetOnATimedExerciseHalvesTheFirstHold() {
        val draft = draftOf(lift(null, hold(seconds = 40), work()))
        val added =
            reducer
                .addWarmupSet(draft, draft.exercises[0].id)
                .exercises[0]
                .sets
                .first()
        assertTrue(added.warmup)
        assertEquals(1, added.reps)
        assertEquals(20, added.holdSeconds)
        assertEquals(60, added.restSeconds)
    }

    @Test
    fun addWarmupSetRefusesCardioAndTheServerCap() {
        val cardio = draftOf(rower())
        assertSame(cardio, reducer.addWarmupSet(cardio, cardio.exercises[0].id))
        val full = draftOf(lift(null, *Array(MAX_WARMUP_SETS) { warm() }, work()))
        assertSame(full, reducer.addWarmupSet(full, full.exercises[0].id))
    }

    @Test
    fun setRestChangesOnlyOpenWorkSetsAndClamps() {
        val draft =
            draftOf(
                lift(
                    null,
                    warm().copy(restSeconds = 60),
                    work(done = true, rest = 120),
                    work(rest = 120),
                    work(rest = 90),
                ),
            )
        val exercise = draft.exercises[0]

        val changed = reducer.setRest(draft, exercise.id, 180).exercises[0]
        assertEquals(listOf(60, 120, 180, 180), changed.sets.map { it.restSeconds })
        assertEquals(180, restSecondsOf(changed))

        val tooHigh = reducer.setRest(draft, exercise.id, 2_000).exercises[0]
        assertEquals(listOf(60, 120, 900, 900), tooHigh.sets.map { it.restSeconds })
        val tooLow = reducer.setRest(draft, exercise.id, -5).exercises[0]
        assertEquals(listOf(60, 120, 0, 0), tooLow.sets.map { it.restSeconds })
    }

    @Test
    fun setRestOnCardioChangesNothing() {
        val draft = draftOf(rower())
        assertSame(draft, reducer.setRest(draft, draft.exercises[0].id, 60))
    }

    @Test
    fun restSecondsFallsBackToTheLastSetOrDefault() {
        val allDone = lift(null, work(done = true, rest = 75), work(done = true, rest = 90))
        assertEquals(90, restSecondsOf(allDone))
        assertEquals(120, restSecondsOf(lift(null)))
    }

    @Test
    fun copyPreviousTakesRepsAndWeightOfTheLastWorkSet() {
        val draft = draftOf(lift(null, work(reps = 5, weightKg = 80.0, done = true), work(reps = 8, weightKg = null)))
        val exercise = draft.exercises[0]
        assertTrue(canCopyPrevious(draft, exercise.id, exercise.sets[1].id))
        assertFalse(canCopyPrevious(draft, exercise.id, exercise.sets[0].id))

        val copied = reducer.copyPrevious(draft, exercise.id, exercise.sets[1].id).exercises[0].sets[1]
        assertEquals(5, copied.reps)
        assertEquals(80.0, copied.weightKg)
        assertFalse(copied.done)
    }

    @Test
    fun copyPreviousIsOfferedOnlyWhereItChangesAnOpenSet() {
        val draft =
            draftOf(
                lift(
                    null,
                    work(reps = 5, weightKg = 80.0),
                    work(reps = 5, weightKg = 80.0),
                    work(reps = 8, weightKg = null),
                    work(reps = 8, weightKg = null, done = true),
                ),
            )
        val exercise = draft.exercises[0]
        assertEquals(
            listOf(false, false, true, false),
            exercise.sets.map { canCopyPrevious(draft, exercise.id, it.id) },
        )
    }

    @Test
    fun movesAPlainExerciseOneStepOrToTheTop() {
        val draft = draftOf(lift(null), lift(1), lift(1), lift(null))
        val ids = draft.exercises.map { it.id }
        assertEquals(
            listOf(1, 2, 0, 3),
            reducer.moveExercise(draft, ids[0], ExerciseMove.Down).exercises.map {
                draft.exercises.indexOfFirst { old ->
                    old.id ==
                        it.id
                }
            },
        )
        val top = reducer.moveExercise(draft, ids[3], ExerciseMove.Top).exercises
        assertEquals(listOf(3, 0, 1, 2), top.map { draft.exercises.indexOfFirst { old -> old.id == it.id } })
        assertEquals(listOf(null, null, 1, 1), top.map { it.superset })
    }

    @Test
    fun movesASupersetAsABlockFromEitherMember() {
        val draft = draftOf(lift(null), lift(1), lift(1), lift(null))
        val ids = draft.exercises.map { it.id }
        val fromA = reducer.moveExercise(draft, ids[1], ExerciseMove.Up)
        val fromB = reducer.moveExercise(draft, ids[2], ExerciseMove.Up)
        assertEquals(fromA, fromB)
        assertEquals(
            listOf(1, 2, 0, 3),
            fromA.exercises.map { draft.exercises.indexOfFirst { old -> old.id == it.id } },
        )
        assertEquals(listOf(1, 1, null, null), fromA.exercises.map { it.superset })
        val down = reducer.moveExercise(draft, ids[2], ExerciseMove.Down)
        assertEquals(listOf(0, 3, 1, 2), down.exercises.map { draft.exercises.indexOfFirst { old -> old.id == it.id } })
    }

    @Test
    fun offersNoMoveThatChangesNothing() {
        val draft = draftOf(lift(null), lift(1), lift(1), lift(null))
        val ids = draft.exercises.map { it.id }
        assertFalse(canMoveExercise(draft, ids[0], ExerciseMove.Up))
        assertFalse(canMoveExercise(draft, ids[0], ExerciseMove.Top))
        assertFalse(canMoveExercise(draft, ids[3], ExerciseMove.Down))
        assertTrue(canMoveExercise(draft, ids[1], ExerciseMove.Top))
        val one = draftOf(lift(null))
        assertFalse(canMoveExercise(one, one.exercises[0].id, ExerciseMove.Down))
    }

    @Test
    fun twoGroupsWithTheSameNumberStayTwoGroups() {
        val draft = draftOf(lift(2), lift(2), lift(null), lift(2), lift(2))
        val id = draft.exercises[2].id
        val moved = reducer.moveExercise(draft, id, ExerciseMove.Top).exercises
        assertEquals(listOf(2, 0, 1, 3, 4), moved.map { draft.exercises.indexOfFirst { old -> old.id == it.id } })
        assertEquals(moved[1].superset, moved[2].superset)
        assertEquals(moved[3].superset, moved[4].superset)
        assertNotEquals(moved[2].superset, moved[3].superset)
    }

    @Test
    fun aStrayNumberNeverJoinsAGroup() {
        val draft = draftOf(lift(1), lift(1), lift(null), lift(1))
        val id = draft.exercises[3].id
        val moved = reducer.moveExercise(draft, id, ExerciseMove.Up).exercises
        assertEquals(listOf(0, 1, 3, 2), moved.map { draft.exercises.indexOfFirst { old -> old.id == it.id } })
        assertEquals(listOf(1, 1, null, null), moved.map { it.superset })
    }

    @Test
    fun droppedMatchesTheIosOffsets() {
        val draft = draftOf(lift(null), lift(1), lift(1), lift(null))
        val order = ExerciseOrder.dropped(draft.exercises, 0, 2)
        assertEquals(listOf(1, 2, 0, 3), order?.order)
        assertEquals(listOf(1, 1, null, null), order?.supersets)
        assertNull(ExerciseOrder.dropped(draft.exercises, 3, 2))
        assertEquals(listOf(0, 3, 1, 2), ExerciseOrder.dropped(draft.exercises, 3, 1)?.order)
        assertEquals(listOf(0, 3, 1, 2), ExerciseOrder.dropped(draft.exercises, 2, 4)?.order)
        assertNull(ExerciseOrder.dropped(draft.exercises, 1, 3))
    }

    @Test
    fun aRunningRestAndStopwatchGoOnWhenMoving() {
        val running = draftOf(lift(null), rower())
        val at = Instant.parse("2026-12-08T18:00:00Z")
        val rest = RestState.Running(at.plusSeconds(90), 90)
        val stopwatch = Stopwatch(running.exercises[1].id, running.exercises[1].sets[0].id, at, 300, cued = false)
        val draft = running.copy(rest = rest, stopwatch = stopwatch)
        val moved = reducer.moveExercise(draft, running.exercises[1].id, ExerciseMove.Top)
        assertEquals(rest, moved.rest)
        assertEquals(stopwatch, moved.stopwatch)
        assertEquals("rower", moved.exercises.first().exerciseId)
    }
}
