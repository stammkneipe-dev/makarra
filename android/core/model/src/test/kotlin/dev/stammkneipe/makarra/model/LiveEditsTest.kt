package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

internal fun catalogExercise(
    id: String = "bench",
    kind: ExerciseKind = ExerciseKind.Strength,
    measure: ExerciseMeasure = ExerciseMeasure.Reps,
    equipment: ExerciseEquipment? = null,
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
    equipment = equipment,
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

/** Issue #158 acceptance on the pure reducer. */
class SupersetEditsTest {
    private val reducer = DefaultWorkoutReducer()
    private val t0: Instant = Instant.parse("2026-12-08T18:00:00Z")

    @Test
    fun linkingTwoStrengthExercisesThenCompletingA1DoesNotRestWhileB1IsOpen() {
        val plain = draftOf(lift(null, work(rest = 90)), lift(null, work(rest = 90)))
        val linked = reducer.linkWithNext(plain, plain.exercises[0].id)
        assertEquals(1, linked.exercises[0].superset)
        assertEquals(1, linked.exercises[1].superset)

        val first = linked.exercises[0]
        val result = reducer.reduce(linked, WorkoutCommand.ToggleSet(first.id, first.sets[0].id), t0)

        assertEquals(
            true,
            result.draft.exercises[0]
                .sets[0]
                .done,
        )
        assertEquals(RestState.Idle, result.draft.rest)
        assertEquals(WorkoutEffect.None, result.effect)
        assertEquals("A1", DefaultWatchFlow.label(SetPath(0, 0), linked.exercises))
        assertEquals("B1", DefaultWatchFlow.label(SetPath(1, 0), linked.exercises))
    }

    @Test
    fun linkingACardioExerciseIsRefusedWithTheEnglishMessage() {
        val draft = draftOf(lift(null, work()), rower())
        assertSame(draft, reducer.linkWithNext(draft, draft.exercises[0].id))
        assertEquals("Only strength exercises form a superset.", linkIssue(draft, draft.exercises[0].id)?.message)
    }

    @Test
    fun aFifthMemberIsRefused() {
        val four = List(4) { lift(1, work()) }
        val draft = draftOf(*four.toTypedArray(), lift(null, work()))
        assertSame(draft, reducer.linkWithNext(draft, draft.exercises[3].id))
        assertEquals("A superset has at most 4 exercises.", linkIssue(draft, draft.exercises[3].id)?.message)
    }

    @Test
    fun linkingTheLastExerciseOrAPairAlreadyLinkedIsANoOp() {
        val draft = draftOf(lift(2, work()), lift(2, work()))
        assertSame(draft, reducer.linkWithNext(draft, draft.exercises[0].id))
        assertSame(draft, reducer.linkWithNext(draft, draft.exercises[1].id))
        assertNull(linkIssue(draft, draft.exercises[1].id))
    }

    @Test
    fun linkingJoinsAnExistingGroupWithItsNumber() {
        val draft = draftOf(lift(3, work()), lift(3, work()), lift(null, work()))
        val linked = reducer.linkWithNext(draft, draft.exercises[1].id)
        assertEquals(listOf(3, 3, 3), linked.exercises.map { it.superset })
    }

    @Test
    fun aLoneSameNumberNeighbourDoesNotMerge() {
        // Linking 0–1 must not reuse 1's stale number when that would also swallow 2.
        val draft = draftOf(lift(null, work()), lift(null, work()), lift(1, work()), lift(1, work()))
        val linked = reducer.linkWithNext(draft, draft.exercises[0].id)
        assertEquals(listOf(2, 2, 1, 1), linked.exercises.map { it.superset })
    }

    @Test
    fun unlinkClearsTheWholeAdjacentRun() {
        val draft = draftOf(lift(1, work()), lift(1, work()), lift(1, work()), lift(4, work()))
        val unlinked = reducer.unlink(draft, draft.exercises[1].id)
        assertEquals(listOf(null, null, null, 4), unlinked.exercises.map { it.superset })
    }
}

class WarmupEditsTest {
    private val reducer = DefaultWorkoutReducer()

    @Test
    fun theRampForAHundredKiloIsFourWarmupsInFront() {
        val draft = draftOf(lift(null, work(weightKg = 100.0), work(weightKg = 100.0)))
        val suggested = reducer.suggestWarmups(draft, draft.exercises[0].id, DefaultWarmupRules).exercises[0]

        val warmups = suggested.sets.take(4)
        assertEquals(listOf(10 to 20.0, 5 to 50.0, 3 to 70.0, 1 to 85.0), warmups.map { it.reps to it.weightKg })
        assertEquals(List(4) { true }, warmups.map { it.warmup })
        assertEquals(List(4) { 60 }, warmups.map { it.restSeconds })
        assertEquals(draft.exercises[0].sets, suggested.sets.drop(4))
    }

    @Test
    fun aSecondSuggestReplacesTheOpenWarmupsAndKeepsDoneOnes() {
        val done = warm(done = true)
        val draft = draftOf(lift(null, done, warm(), work(weightKg = 60.0)))
        val sets = reducer.suggestWarmups(draft, draft.exercises[0].id, DefaultWarmupRules).exercises[0].sets
        assertEquals(done, sets.first())
        assertEquals(listOf(20.0, 30.0, 42.5, 50.0, 60.0), sets.drop(1).map { it.weightKg })
    }

    @Test
    fun noRampAtOrBelowTheBarOrWithoutWeight() {
        listOf(20.0, null).forEach { kg ->
            val draft = draftOf(lift(null, work(weightKg = kg)))
            assertSame(draft, reducer.suggestWarmups(draft, draft.exercises[0].id, DefaultWarmupRules), "$kg")
        }
    }

    @Test
    fun aHoldGetsNoRamp() {
        val exercise = lift(null, hold().copy(weightKg = 40.0)).copy(measure = ExerciseMeasure.Time)
        val draft = draftOf(exercise)
        assertSame(draft, reducer.suggestWarmups(draft, exercise.id, DefaultWarmupRules))
    }

    @Test
    fun toggleWarmupMovesTheSetToTheEndOfTheWarmups() {
        val draft = draftOf(lift(null, warm(), work(reps = 5), work(reps = 6)))
        val exercise = draft.exercises[0]

        val toggled = reducer.toggleWarmup(draft, exercise.id, exercise.sets[2].id).exercises[0].sets

        assertEquals(listOf(true, true, false), toggled.map { it.warmup })
        assertEquals(listOf(10, 6, 5), toggled.map { it.reps })
        val back = reducer.toggleWarmup(draft, exercise.id, exercise.sets[0].id).exercises[0].sets
        assertEquals(listOf(false, false, false), back.map { it.warmup })
    }

    @Test
    fun toggleWarmupOnACardioSetIsANoOp() {
        val draft = draftOf(rower())
        val exercise = draft.exercises[0]
        assertSame(draft, reducer.toggleWarmup(draft, exercise.id, exercise.sets[0].id))
    }
}
