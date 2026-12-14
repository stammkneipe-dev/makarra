package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** Issue #276: a swap changes this workout's draft only, never the plan. */
class ExerciseSwapTest {
    private var newIds = 0
    private val reducer = DefaultWorkoutReducer(newId = { LocalId("new-${newIds++}") })

    private fun catalogExercise(
        id: String = "other",
        name: String = "Schrägbank",
        kind: ExerciseKind = ExerciseKind.Strength,
        measure: ExerciseMeasure = ExerciseMeasure.Reps,
    ) = Exercise(
        id = id,
        userId = null,
        name = name,
        muscleGroup = "chest",
        kind = kind,
        videoUrl = null,
        nameDe = null,
        instructions = emptyList(),
        instructionsDe = emptyList(),
        displayName = name,
        displayInstructions = emptyList(),
        imageCount = 0,
        createdAt = "2026-01-01T00:00:00Z",
        muscles = emptyList(),
        equipment = null,
        notes = null,
        archivedAt = null,
        measure = measure,
    )

    @Test
    fun swapBeforeAnySetReplacesTheEntryInPlace() {
        val original = lift(2, work(), work(), work())
        val draft = draftOf(original, lift(null, work()), planId = "plan-1")

        val swapped = reducer.swapExercise(draft, original.id, catalogExercise())

        assertEquals(2, swapped.exercises.size)
        val entry = swapped.exercises[0]
        assertEquals(original.id, entry.id)
        assertEquals("other", entry.exerciseId)
        assertEquals("Schrägbank", entry.name)
        assertEquals(2, entry.superset)
        assertEquals(original.sets, entry.sets)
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
        assertEquals("other", moved.exerciseId)
        assertEquals(listOf(false, false), moved.sets.map { it.done })
        assertEquals(original.sets.drop(1), moved.sets)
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

        val back = reducer.swapExercise(swapped, moved.id, catalogExercise(id = "ex", name = "Lift"))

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

        assertSame(again, reducer.swapExercise(again, open.id, catalogExercise(id = "ex", name = "Lift")))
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
