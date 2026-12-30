package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** Issue #276: a swap changes this workout's draft only, never the plan. */
class ExerciseSwapTest {
    private var newIds = 0
    private val reducer = DefaultWorkoutReducer(newId = { LocalId("new-${newIds++}") })

    @Test
    fun swapBeforeAnySetReplacesTheEntryInPlace() {
        val original = lift(2, work(), work(), work())
        val draft = draftOf(original, lift(null, work()), planId = "plan-1")

        val swapped = reducer.swapExercise(draft, original.id, catalogExercise())

        assertEquals(2, swapped.exercises.size)
        val entry = swapped.exercises[0]
        assertEquals(original.id, entry.id)
        assertEquals("bench", entry.exerciseId)
        assertEquals("Name bench", entry.name)
        assertEquals(2, entry.superset)
        assertEquals(original.sets.map { it.copy(weightKg = null) }, entry.sets)
        assertEquals("plan-1", swapped.planId)
        assertEquals(draft.exercises[1], swapped.exercises[1])
    }

    @Test
    fun doneSetsStayAndOpenSetsMoveToASecondEntry() {
        val original = lift(1, work(done = true), work(), work())
        val draft = draftOf(original, lift(null, work()), planId = "plan-1")

        val swapped = reducer.swapExercise(draft, original.id, catalogExercise())

        assertEquals(3, swapped.exercises.size)
        val kept = swapped.exercises[0]
        val moved = swapped.exercises[1]
        assertEquals(original.id, kept.id)
        assertEquals("ex", kept.exerciseId)
        assertEquals(listOf(true), kept.sets.map { it.done })
        assertEquals(null, kept.superset)
        assertEquals("new-0", moved.id.value)
        assertEquals("bench", moved.exerciseId)
        assertEquals(listOf(false, false), moved.sets.map { it.done })
        assertEquals(original.sets.drop(1).map { it.copy(weightKg = null) }, moved.sets)
        assertEquals(50.0, kept.sets.single().weightKg)
        assertEquals(1, moved.superset)
        assertEquals("ex", moved.replacesExerciseId)
        assertEquals("plan-1", swapped.planId)
        assertEquals(draft.exercises[1], swapped.exercises[2])
    }

    @Test
    fun aRunningStopwatchFollowsItsSet() {
        val watchSet = hold()
        val original = lift(null, work(done = true), watchSet)
        val running = Stopwatch(original.id, watchSet.id, Instant.parse("2026-12-02T18:01:00Z"), 30, cued = false)
        val draft = draftOf(original).copy(stopwatch = running)

        val swapped = reducer.swapExercise(draft, original.id, catalogExercise(measure = ExerciseMeasure.Time))

        assertEquals(swapped.exercises[1].id, swapped.stopwatch?.exerciseId)
        assertEquals(watchSet.id, swapped.stopwatch?.setId)
    }

    @Test
    fun aSwapAcrossSetModesIsRefused() {
        val original = lift(null, work(done = true), work())
        val draft = draftOf(original)

        assertSame(draft, reducer.swapExercise(draft, original.id, catalogExercise(measure = ExerciseMeasure.Time)))
        assertSame(draft, reducer.swapExercise(draft, original.id, catalogExercise(kind = ExerciseKind.Cardio)))
        assertSame(draft, reducer.swapExercise(draft, original.id, catalogExercise(kind = ExerciseKind.Bike)))

        val held = lift(null, work(done = true), hold())
        val heldDraft = draftOf(held)

        assertSame(heldDraft, reducer.swapExercise(heldDraft, held.id, catalogExercise()))
        assertEquals(
            ExerciseMeasure.Time,
            reducer
                .swapExercise(heldDraft, held.id, catalogExercise(measure = ExerciseMeasure.Time))
                .exercises[1]
                .measure,
        )
    }

    @Test
    fun aSplitSupersetMemberLeavesTheGroupAtFour() {
        val member = lift(1, work(done = true), work())
        val others = List(3) { lift(1, work(), work()) }
        val draft = draftOf(member, *others.toTypedArray())

        val swapped = reducer.swapExercise(draft, member.id, catalogExercise())

        assertEquals(5, swapped.exercises.size)
        assertEquals(null, swapped.exercises[0].superset)
        assertEquals(4, swapped.exercises.count { it.superset == 1 })
    }

    @Test
    fun swappingBackMergesIntoTheOriginalAndClearsTheMarker() {
        val original = lift(1, work(done = true), work(), work())
        val draft = draftOf(original)
        val swapped = reducer.swapExercise(draft, original.id, catalogExercise())
        val moved = swapped.exercises[1]

        val back = reducer.swapExercise(swapped, moved.id, catalogExercise(id = "ex"))

        assertEquals(1, back.exercises.size)
        assertEquals("ex", back.exercises[0].exerciseId)
        assertEquals(null, back.exercises[0].replacesExerciseId)
        assertEquals(3, back.exercises[0].sets.size)
        assertEquals(1, back.exercises[0].superset)
    }

    @Test
    fun nothingOpenOrTheSameExerciseChangesNothing() {
        val finished = lift(null, work(done = true))
        val draft = draftOf(finished)

        assertSame(draft, reducer.swapExercise(draft, finished.id, catalogExercise()))

        val open = lift(null, work())
        val again = draftOf(open)

        assertSame(again, reducer.swapExercise(again, open.id, catalogExercise(id = "ex")))
    }

    /** ADR-029: the plate hint follows the swapped-to exercise, in place, split, and back. */
    @Test
    fun equipmentFollowsEverySwapPath() {
        val barbell = lift(null, work(), work()).copy(equipment = ExerciseEquipment.Barbell)
        val dumbbell = catalogExercise(equipment = ExerciseEquipment.Dumbbell)

        val inPlace = reducer.swapExercise(draftOf(barbell), barbell.id, dumbbell)
        assertEquals(ExerciseEquipment.Dumbbell, inPlace.exercises[0].equipment)

        val backAgain =
            reducer.swapExercise(
                inPlace,
                barbell.id,
                catalogExercise(id = "ex", equipment = ExerciseEquipment.Barbell),
            )
        assertEquals(ExerciseEquipment.Barbell, backAgain.exercises[0].equipment)

        val mixed =
            lift(null, work(done = true), work()).copy(equipment = ExerciseEquipment.Barbell)
        val split = reducer.swapExercise(draftOf(mixed), mixed.id, dumbbell)
        assertEquals(ExerciseEquipment.Barbell, split.exercises[0].equipment)
        assertEquals(ExerciseEquipment.Dumbbell, split.exercises[1].equipment)

        val merged =
            reducer.swapExercise(
                split,
                split.exercises[1].id,
                catalogExercise(id = "ex", equipment = ExerciseEquipment.Barbell),
            )
        assertEquals(1, merged.exercises.size)
        assertEquals(ExerciseEquipment.Barbell, merged.exercises[0].equipment)
    }

    @Test
    fun anInPlaceSwapClearsCarriedWeightsIncludingZeroAndWarmups() {
        val original = lift(null, warm(), work(weightKg = 75.0), work(weightKg = 0.0))
        val swapped = reducer.swapExercise(draftOf(original), original.id, catalogExercise())

        assertEquals(listOf(null, null, null), swapped.exercises[0].sets.map { it.weightKg })
    }

    @Test
    fun aSplitSwapClearsOpenWeightsAndKeepsDoneWeights() {
        val original = lift(null, work(done = true, weightKg = 75.0), warm(), work(weightKg = 0.0))
        val swapped = reducer.swapExercise(draftOf(original), original.id, catalogExercise())

        val kept = swapped.exercises[0]
        val moved = swapped.exercises[1]
        assertEquals(listOf(75.0), kept.sets.map { it.weightKg })
        assertEquals(listOf(null, null), moved.sets.map { it.weightKg })
    }

    @Test
    fun swappingBackClearsTheNewExercisesOpenWeight() {
        val original = lift(null, work(done = true, weightKg = 75.0), work(weightKg = 75.0))
        val swapped = reducer.swapExercise(draftOf(original), original.id, catalogExercise())
        val moved = swapped.exercises[1]
        val withNewWeight =
            swapped.copy(
                exercises =
                    swapped.exercises.map {
                        if (it.id == moved.id) it.copy(sets = it.sets.map { set -> set.copy(weightKg = 30.0) }) else it
                    },
            )

        val back = reducer.swapExercise(withNewWeight, moved.id, catalogExercise(id = "ex"))

        assertEquals(listOf(75.0, null), back.exercises[0].sets.map { it.weightKg })
    }

    @Test
    fun theShapeOfTheNewExerciseComesAlong() {
        val original = lift(null, hold())
        val draft = draftOf(original)

        val swapped =
            reducer.swapExercise(
                draft,
                original.id,
                catalogExercise(kind = ExerciseKind.Strength, measure = ExerciseMeasure.Time),
            )

        assertEquals(ExerciseMeasure.Time, swapped.exercises[0].measure)
    }
}
