package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Vectors from `ios/MakarraTests` for `FloatingAction`, `openSetCount` and the weight prefill (#125, #227). */
class LiveFlowTest {
    private fun WorkoutDraft.done(
        exercise: Int,
        set: Int,
    ) = copy(
        exercises =
            exercises.mapIndexed { i, e ->
                if (i != exercise) {
                    e
                } else {
                    e.copy(sets = e.sets.mapIndexed { j, s -> if (j == set) s.copy(done = true) else s })
                }
            },
    )

    @Test
    fun anEmptyWorkoutHasNoAction() {
        assertEquals(FloatingAction.None, draftOf().floatingAction)
    }

    @Test
    fun theBarTicksTheNextOpenSetInFlowOrder() {
        val draft = draftOf(lift(1, work(), work()), lift(1, work(), work()))
        val first = assertIs<FloatingAction.CompleteNext>(draft.floatingAction)
        assertEquals(SetPath(0, 0), first.path)
        // A superset alternates: A1 then B1.
        val second = assertIs<FloatingAction.CompleteNext>(draft.done(0, 0).floatingAction)
        assertEquals(SetPath(1, 0), second.path)
        assertEquals(SetTarget(draft.exercises[1].id, draft.exercises[1].sets[0].id), second.target)
    }

    @Test
    fun aHoldStartsItsStopwatchAndARunningStopwatchStops() {
        val draft = draftOf(lift(null, hold()))
        val start = assertIs<FloatingAction.StartStopwatch>(draft.floatingAction)
        val running =
            draft.copy(
                stopwatch = Stopwatch(start.target.exerciseId, start.target.setId, Instant.EPOCH, 30, cued = false),
            )
        assertEquals(FloatingAction.StopStopwatch, running.floatingAction)
    }

    @Test
    fun finishOnlyOnceEverySetIsDoneAndAWorkSetIsAmongThem() {
        val onlyWarmups = draftOf(lift(null, warm(done = true)))
        assertEquals(FloatingAction.None, onlyWarmups.floatingAction)
        assertFalse(onlyWarmups.canFinish)

        val draft = draftOf(lift(null, warm(done = true), work(done = true)))
        assertEquals(FloatingAction.Finish, draft.floatingAction)
        assertTrue(draft.canFinish)
    }

    @Test
    fun openAndDoneCountsIncludeWarmups() {
        val draft = draftOf(lift(null, warm(done = true), work(), work()), lift(null, work(done = true)))
        assertEquals(2, draft.openSetCount)
        assertEquals(2, draft.doneSetCount)
    }

    @Test
    fun theSuggestedWeightIsTheHeaviestTheHintNames() {
        assertNull(Progression.NoHistory(3, 8).suggestedWeightKg)
        assertEquals(62.5, Progression.AddWeight(62.5, 8, 3).suggestedWeightKg)
        assertEquals(60.0, Progression.AddReps(60.0, emptyList()).suggestedWeightKg)
        assertEquals(
            70.0,
            Progression.Repeat(listOf(RepeatSet(1, 5, 65.0), RepeatSet(2, 5, 70.0))).suggestedWeightKg,
        )
    }

    @Test
    fun onlyRepsExercisesWithoutAnyWeightNeedOne() {
        val empty = lift(null, work(weightKg = null), work(weightKg = null), name = "Leer")
        val typed = lift(null, work(weightKg = null), work(weightKg = 40.0), name = "Getippt")
        val started = lift(null, work(done = true, weightKg = null), work(weightKg = null), name = "Begonnen")
        val draft = draftOf(empty, typed, started, rower(), lift(null, hold(), name = "Halten"))
        assertEquals(listOf("Leer"), draft.exercisesNeedingWeight.map { it.name })
    }

    @Test
    fun prefillFillsOpenWorkSetsWithoutAWeightAndLeavesTheRest() {
        val exercise =
            lift(null, warm(), work(weightKg = null), work(weightKg = 55.0), work(done = true, weightKg = null))
        val draft = draftOf(exercise)

        val sets = draft.prefill(exercise.id, exercise.exerciseId, 60.0).exercises[0].sets

        assertEquals(listOf(20.0, 60.0, 55.0, null), sets.map { it.weightKg })
    }

    @Test
    fun prefillIgnoresBodyweightOutOfRangeAndASwappedEntry() {
        val exercise = lift(null, work(weightKg = null))
        val draft = draftOf(exercise)
        assertSame(draft, draft.prefill(exercise.id, exercise.exerciseId, 0.0))
        assertSame(draft, draft.prefill(exercise.id, exercise.exerciseId, 500.5))
        // The hint was read for another catalog id: the entry was swapped meanwhile.
        assertEquals(draft, draft.prefill(exercise.id, "other", 60.0))
    }
}
