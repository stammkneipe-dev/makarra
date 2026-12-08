package dev.stammkneipe.makarra.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

internal fun catalogExercise(
    id: String = "bench",
    kind: ExerciseKind = ExerciseKind.Strength,
    measure: ExerciseMeasure = ExerciseMeasure.Reps,
) = Exercise(
    id = id,
    userId = null,
    name = id,
    muscleGroup = "chest",
    kind = kind,
    videoUrl = null,
    nameDe = null,
    instructions = emptyList(),
    instructionsDe = emptyList(),
    displayName = "Name $id",
    displayInstructions = emptyList(),
    imageCount = 0,
    createdAt = "2026-01-01T00:00:00Z",
    muscles = emptyList(),
    equipment = null,
    notes = null,
    archivedAt = null,
    measure = measure,
)

/** Issue #155: `addExercise` appends one open starter set; a bike exercise is refused. */
class AddExerciseTest {
    private var counter = 0
    private val reducer = DefaultWorkoutReducer(newId = { LocalId("id-${counter++}") })

    @Test
    fun aRepExerciseGetsEightRepsWithoutWeight() {
        val draft = reducer.addExercise(draftOf(), catalogExercise())

        val added = draft.exercises.single()
        assertEquals("bench", added.exerciseId)
        assertEquals("Name bench", added.name)
        assertNull(added.superset)
        val set = added.sets.single()
        assertEquals(8, set.reps)
        assertNull(set.weightKg)
        assertEquals(120, set.restSeconds)
        assertEquals(false, set.done)
        assertEquals(false, set.usesStopwatch)
        assertNotEquals(added.id, set.id)
    }

    @Test
    fun aTimeExerciseGetsAThirtySecondHold() {
        val set = reducer.addExercise(draftOf(), catalogExercise(measure = ExerciseMeasure.Time)).exercises[0].sets[0]
        assertEquals(30, set.holdSeconds)
        assertEquals(1, set.reps)
        assertNull(set.cardio)
    }

    @Test
    fun aCardioExerciseGetsAFiveMinuteInterval() {
        val exercise = reducer.addExercise(draftOf(), catalogExercise(kind = ExerciseKind.Cardio)).exercises[0]
        assertEquals(ExerciseKind.Cardio, exercise.kind)
        assertEquals(CardioInterval(300, null, null), exercise.sets[0].cardio)
        assertNull(exercise.sets[0].holdSeconds)
    }

    @Test
    fun aBikeExerciseIsRefused() {
        val draft = draftOf(lift(null, work()))
        assertSame(draft, reducer.addExercise(draft, catalogExercise(kind = ExerciseKind.Bike)))
    }

    @Test
    fun appendsAfterTheExistingExercises() {
        val first = lift(null, work())
        val draft = reducer.addExercise(draftOf(first), catalogExercise("row"))
        assertEquals(listOf(first.exerciseId, "row"), draft.exercises.map { it.exerciseId })
    }
}
