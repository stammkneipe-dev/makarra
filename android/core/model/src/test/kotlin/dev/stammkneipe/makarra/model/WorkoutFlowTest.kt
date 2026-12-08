package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private var nextFixtureId = 0

internal fun fixtureId(prefix: String) = LocalId("$prefix-${nextFixtureId++}")

internal fun work(
    done: Boolean = false,
    rest: Int = 90,
    reps: Int = 8,
    weightKg: Double? = 50.0,
) = DraftSet(fixtureId("s"), reps, weightKg, rest, done, cardio = null, warmup = false, holdSeconds = null)

internal fun warm(done: Boolean = false) = work(done = done, rest = 60, reps = 10, weightKg = 20.0).copy(warmup = true)

internal fun hold(
    seconds: Int = 30,
    rest: Int = 60,
) = DraftSet(fixtureId("s"), 1, null, rest, done = false, cardio = null, warmup = false, holdSeconds = seconds)

internal fun cardioSet(
    seconds: Int = 600,
    rest: Int = 0,
) = DraftSet(
    fixtureId("s"),
    1,
    null,
    rest,
    done = false,
    cardio = CardioInterval(seconds, 5, null),
    warmup = false,
    holdSeconds = null,
)

internal fun lift(
    superset: Int?,
    vararg sets: DraftSet,
    name: String = "Lift",
) = DraftExercise(
    fixtureId("e"),
    "ex",
    name,
    ExerciseKind.Strength,
    ExerciseMeasure.Reps,
    null,
    sets.toList(),
    superset,
)

internal fun rower(superset: Int? = null) =
    DraftExercise(
        fixtureId("e"),
        "rower",
        "Rudern",
        ExerciseKind.Cardio,
        ExerciseMeasure.Reps,
        null,
        listOf(cardioSet()),
        superset,
    )

internal fun draftOf(
    vararg exercises: DraftExercise,
    planId: String? = null,
) = WorkoutDraft(
    clientRequestId = "app-1",
    planId = planId,
    title = "Push",
    performedOn = CalendarDate("2026-12-02"),
    exercises = exercises.toList(),
    rest = RestState.Idle,
    startedAt = Instant.parse("2026-12-02T18:00:00Z"),
    recorder = HealthRecorder.Off,
    stopwatch = null,
)

/** Vectors from `ios/MakarraTests/WorkoutFlowTests.swift`. */
class WorkoutFlowTest {
    private val flow = DefaultWatchFlow

    /** Walks the flow by checking off whatever comes next, recording labels in order. */
    private fun walk(start: List<DraftExercise>): List<String> {
        var exercises = start
        val order = mutableListOf<String>()
        while (true) {
            val path = flow.nextOpenSet(exercises) ?: break
            val set = exercises[path.exercise].sets[path.set]
            order.add(flow.label(path, exercises) ?: ((if (set.warmup) "W" else "S") + path.exercise))
            exercises =
                exercises.mapIndexed { i, e ->
                    if (i !=
                        path.exercise
                    ) {
                        e
                    } else {
                        e.copy(sets = e.sets.mapIndexed { j, s -> if (j == path.set) s.copy(done = true) else s })
                    }
                }
        }
        return order
    }

    private fun path(
        exercise: Int,
        set: Int,
    ) = SetPath(exercise, set)

    @Test
    fun warmsUpBothMembersThenAlternatesRounds() {
        val pair = listOf(lift(1, warm(), work(), work()), lift(1, warm(), work(), work()))
        assertEquals(listOf("W0", "W1", "A1", "B1", "A2", "B2"), walk(pair))
    }

    @Test
    fun aRoundHoldsOnlyMembersWithThatWorkSet() {
        val uneven = listOf(lift(1, work(), work(), work(), work()), lift(1, work(), work(), work()))
        assertEquals(listOf("A1", "B1", "A2", "B2", "A3", "B3", "A4"), walk(uneven))
    }

    @Test
    fun plainExercisesRunInOrderWarmupsFirst() {
        val plain = listOf(lift(null, warm(), work(), work()), lift(null, work()))
        assertEquals(listOf("W0", "S0", "S0", "S1"), walk(plain))
    }

    @Test
    fun restsOnlyWhenTheRoundIsClosedWithTheClosingSetsRest() {
        val started = listOf(lift(1, work(true, rest = 120)), lift(1, work(rest = 150)))
        assertEquals(AfterSet.Next, flow.after(path(0, 0), started))

        val closed = listOf(lift(1, work(true, rest = 120)), lift(1, work(true, rest = 150)))
        assertEquals(AfterSet.Rest(150), flow.after(path(1, 0), closed))
    }

    @Test
    fun checkingOffInAnotherOrderRestsAfterTheLastOne() {
        val bFirst = listOf(lift(1, work(rest = 120)), lift(1, work(true, rest = 150)))
        assertEquals(AfterSet.Next, flow.after(path(1, 0), bFirst))

        val thenA = listOf(lift(1, work(true, rest = 120)), lift(1, work(true, rest = 150)))
        assertEquals(AfterSet.Rest(120), flow.after(path(0, 0), thenA))
    }

    @Test
    fun aLongerMemberClosesItsLastRoundAlone() {
        val tail = listOf(lift(1, work(true), work(true)), lift(1, work(true)))
        assertEquals(AfterSet.Rest(90), flow.after(path(0, 1), tail))
    }

    @Test
    fun warmupsAndPlainExercisesRestAsBefore() {
        val pair = listOf(lift(1, warm(true), work()), lift(1, work()))
        assertEquals(AfterSet.Rest(60), flow.after(path(0, 0), pair))

        val plain = listOf(lift(null, work(true)), lift(null, work()))
        assertEquals(AfterSet.Rest(90), flow.after(path(0, 0), plain))
    }

    @Test
    fun aLoneNumberAndCardioNeverGroup() {
        val apart = listOf(lift(1, work()), lift(null, work()), lift(1, work()))
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), flow.blocks(apart))
        assertEquals(listOf(listOf(0), listOf(1)), flow.blocks(listOf(lift(1, work()), rower(superset = 1))))
        assertNull(flow.label(path(0, 0), listOf(lift(1, work()))))
    }

    @Test
    fun aGroupStopsAtFourMembers() {
        val five = List(5) { lift(1, work()) }
        assertEquals(listOf(listOf(0, 1, 2, 3), listOf(4)), flow.blocks(five))
        assertEquals("D1", flow.label(path(3, 0), five))
        assertNull(flow.label(path(4, 0), five))
    }

    @Test
    fun labelsMembersByLetterAndRound() {
        val trio = listOf(lift(2, warm(), work(), work()), lift(2, work()), lift(2, work()))
        assertEquals("A2", flow.label(path(0, 2), trio))
        assertEquals("C1", flow.label(path(2, 0), trio))
        assertNull(flow.label(path(0, 0), trio))
    }
}
