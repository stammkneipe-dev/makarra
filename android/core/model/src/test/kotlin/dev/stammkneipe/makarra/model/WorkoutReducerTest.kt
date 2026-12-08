package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchSnapshotTest {
    private val flow = DefaultWatchFlow

    @Test
    fun stepsFollowTheFlowWithWhatEachStarts() {
        val draft = draftOf(lift(1, work(rest = 120), name = "Bank"), lift(1, work(rest = 150), name = "Rudern"))
        val snapshot = flow.snapshot(draft, applied = listOf("c1"), heartRateBpm = 131)

        assertEquals(listOf("A1 Bank", "B1 Rudern"), snapshot.steps.map { it.set.heading })
        assertEquals(listOf(AfterSet.Next, AfterSet.Rest(150)), snapshot.steps.map { it.after })
        assertEquals(snapshot.steps.first().set, snapshot.next)
        assertEquals("Satz 1", snapshot.next?.label)
        assertEquals(listOf("c1"), snapshot.applied)
        assertEquals(131, snapshot.heartRateBpm)
        assertEquals(0, snapshot.setsDone)
        assertEquals(2, snapshot.setsTotal)
        assertEquals("app-1", snapshot.clientRequestId)
    }

    @Test
    fun neverMoreThanSixtySteps() {
        val draft = draftOf(lift(null, *Array(70) { work() }))
        val snapshot = flow.snapshot(draft, emptyList(), heartRateBpm = null)
        assertEquals(60, snapshot.steps.size)
        assertEquals(70, snapshot.setsTotal)
        assertNull(snapshot.heartRateBpm)
    }

    @Test
    fun doneWorkoutHasNoNextAndCarriesRestAndStopwatch() {
        val ends = Instant.parse("2026-12-02T18:05:00Z")
        val exercise = lift(null, work(done = true))
        val stopwatch = Stopwatch(exercise.id, exercise.sets[0].id, ends, 30, cued = false)
        val draft = draftOf(exercise).copy(rest = RestState.Running(ends, 90), stopwatch = stopwatch)
        val snapshot = flow.snapshot(draft, emptyList(), null)
        assertNull(snapshot.next)
        assertEquals(emptyList(), snapshot.steps)
        assertEquals(ends, snapshot.restEndsAt)
        assertEquals(1, snapshot.setsDone)
        assertEquals(WatchStopwatch(exercise.id, exercise.sets[0].id, ends, 30), snapshot.stopwatch)
    }
}

/** PLAN.md section 5, the `WorkoutReducer.reduce` table, and the edge cases of issue #147. */
class WorkoutReducerTest {
    private val reducer = DefaultWorkoutReducer()
    private val t0: Instant = Instant.parse("2026-12-02T18:10:00Z")

    private fun WorkoutDraft.set(
        exercise: Int,
        set: Int,
    ) = exercises[exercise].sets[set]

    private fun toggle(
        draft: WorkoutDraft,
        exercise: Int,
        set: Int,
        at: Instant = t0,
    ) = reducer.reduce(draft, WorkoutCommand.ToggleSet(draft.exercises[exercise].id, draft.set(exercise, set).id), at)

    private fun startStopwatch(
        draft: WorkoutDraft,
        exercise: Int,
        set: Int,
    ) = reducer.reduce(
        draft,
        WorkoutCommand.StartStopwatch(draft.exercises[exercise].id, draft.set(exercise, set).id),
        t0,
    )

    @Test
    fun toggleMarksDoneAndStartsTheSetsRest() {
        val result = toggle(draftOf(lift(null, work(rest = 90), work())), 0, 0)
        val ends = t0.plusSeconds(90)
        assertTrue(result.draft.set(0, 0).done)
        assertEquals(RestState.Running(ends, 90), result.draft.rest)
        assertEquals(WorkoutEffect.RestStarted(ends, 90), result.effect)
    }

    @Test
    fun uncheckKeepsARunningRest() {
        val checked = toggle(draftOf(lift(null, work(rest = 90))), 0, 0).draft
        val result = toggle(checked, 0, 0, at = t0.plusSeconds(10))
        assertFalse(result.draft.set(0, 0).done)
        assertEquals(checked.rest, result.draft.rest)
        assertEquals(WorkoutEffect.None, result.effect)
    }

    @Test
    fun toggleOnAStopwatchSetChangesNothing() {
        val draft = draftOf(lift(null, hold()))
        assertEquals(ReduceResult(draft, WorkoutEffect.None), toggle(draft, 0, 0))
    }

    @Test
    fun unknownIdsAreANoOp() {
        val draft = draftOf(lift(null, work()))
        val missing = LocalId("missing")
        val commands =
            listOf(
                WorkoutCommand.ToggleSet(draft.exercises[0].id, missing),
                WorkoutCommand.EditSet(missing, draft.set(0, 0).id, 1, 1.0),
                WorkoutCommand.CompleteSet(draft.exercises[0].id, missing, 1, 1.0),
                WorkoutCommand.StartStopwatch(missing, missing),
                WorkoutCommand.CompleteStopwatch,
            )
        commands.forEach { assertEquals(ReduceResult(draft, WorkoutEffect.None), reducer.reduce(draft, it, t0), "$it") }
    }

    @Test
    fun supersetMembersDoNotRestBetweenLettersButWhenTheRoundCloses() {
        val draft = draftOf(lift(1, work(rest = 120)), lift(1, work(rest = 150)))
        val first = toggle(draft, 0, 0)
        assertEquals(WorkoutEffect.None, first.effect)
        assertEquals(RestState.Idle, first.draft.rest)

        val closed = toggle(first.draft, 1, 0)
        assertEquals(WorkoutEffect.RestStarted(t0.plusSeconds(150), 150), closed.effect)
    }

    @Test
    fun nextMemberEndsARunningRest() {
        val draft = draftOf(lift(1, work(), work()), lift(1, work(), work()))
        val roundOne = toggle(toggle(draft, 0, 0).draft, 1, 0).draft
        assertTrue(roundOne.rest is RestState.Running)
        val next = toggle(roundOne, 0, 1)
        assertEquals(RestState.Idle, next.draft.rest)
        assertEquals(WorkoutEffect.None, next.effect)
    }

    @Test
    fun workSetWithZeroRestGetsTheDefaultOfTwoMinutes() {
        val result = toggle(draftOf(lift(null, work(rest = 0))), 0, 0)
        assertEquals(WorkoutEffect.RestStarted(t0.plusSeconds(120), 120), result.effect)
    }

    @Test
    fun warmupWithZeroRestStaysIdle() {
        val zeroWarmup = warm().copy(restSeconds = 0)
        val result = toggle(draftOf(lift(null, zeroWarmup, work())), 0, 0)
        assertEquals(RestState.Idle, result.draft.rest)
        assertEquals(WorkoutEffect.None, result.effect)
    }

    @Test
    fun editReplacesRepsAndWeightOfAnOpenSetOnly() {
        val draft = draftOf(lift(null, work(reps = 8, weightKg = 50.0), work(done = true, reps = 8, weightKg = 50.0)))
        val id = draft.exercises[0].id
        val edited = reducer.reduce(draft, WorkoutCommand.EditSet(id, draft.set(0, 0).id, 5, null), t0)
        assertEquals(5, edited.draft.set(0, 0).reps)
        assertNull(edited.draft.set(0, 0).weightKg)
        assertFalse(edited.draft.set(0, 0).done)
        assertEquals(WorkoutEffect.None, edited.effect)

        val ignored = reducer.reduce(draft, WorkoutCommand.EditSet(id, draft.set(0, 1).id, 1, 1.0), t0)
        assertEquals(draft, ignored.draft)
    }

    @Test
    fun completeWritesValuesThenRestsAndASecondCompleteIsANoOp() {
        val draft = draftOf(lift(null, work(rest = 90, reps = 8, weightKg = null)))
        val command = WorkoutCommand.CompleteSet(draft.exercises[0].id, draft.set(0, 0).id, 6, 62.5)
        val once = reducer.reduce(draft, command, t0)
        val expected = work(done = true, rest = 90, reps = 6, weightKg = 62.5).copy(id = draft.set(0, 0).id)
        assertEquals(expected, once.draft.set(0, 0))
        assertEquals(WorkoutEffect.RestStarted(t0.plusSeconds(90), 90), once.effect)

        val twice = reducer.reduce(once.draft, command.copy(reps = 1), t0.plusSeconds(5))
        assertEquals(ReduceResult(once.draft, WorkoutEffect.None), twice)
    }

    @Test
    fun startStopwatchClearsRestAndStartsOnAnOpenTimedSet() {
        val draft = draftOf(lift(null, hold(seconds = 45))).copy(rest = RestState.Running(t0.plusSeconds(60), 90))
        val result = startStopwatch(draft, 0, 0)
        assertEquals(RestState.Idle, result.draft.rest)
        assertEquals(Stopwatch(draft.exercises[0].id, draft.set(0, 0).id, t0, 45, cued = false), result.draft.stopwatch)
        assertEquals(WorkoutEffect.StopwatchStarted(draft.set(0, 0).id, t0, 45), result.effect)
    }

    @Test
    fun startStopwatchIsRefusedWhileOneRunsOnADoneSetOrARepSet() {
        val draft = draftOf(lift(null, hold(), hold(), work()))
        val running = startStopwatch(draft, 0, 0).draft
        assertEquals(ReduceResult(running, WorkoutEffect.None), startStopwatch(running, 0, 1))
        assertEquals(ReduceResult(draft, WorkoutEffect.None), startStopwatch(draft, 0, 2))
        val done = draft.copy(exercises = listOf(draft.exercises[0].copy(sets = listOf(hold().copy(done = true)))))
        assertEquals(ReduceResult(done, WorkoutEffect.None), startStopwatch(done, 0, 0))
    }

    @Test
    fun completeStopwatchWritesRoundedSecondsAndRests() {
        val running = startStopwatch(draftOf(lift(null, hold(seconds = 30, rest = 60))), 0, 0).draft
        val result = reducer.reduce(running, WorkoutCommand.CompleteStopwatch, t0.plusMillis(41_500))
        assertEquals(42, result.draft.set(0, 0).holdSeconds)
        assertTrue(result.draft.set(0, 0).done)
        assertNull(result.draft.stopwatch)
        assertEquals(WorkoutEffect.RestStarted(t0.plusMillis(41_500).plusSeconds(60), 60), result.effect)
    }

    @Test
    fun completeStopwatchClampsToOneAndToTenHours() {
        val running = startStopwatch(draftOf(lift(null, hold())), 0, 0).draft
        val long = reducer.reduce(running, WorkoutCommand.CompleteStopwatch, t0.plusSeconds(50_000))
        assertEquals(36_000, long.draft.set(0, 0).holdSeconds)
        val instant = reducer.reduce(running, WorkoutCommand.CompleteStopwatch, t0)
        assertEquals(1, instant.draft.set(0, 0).holdSeconds)
    }

    @Test
    fun completeStopwatchWithoutOneRunningIsANoOp() {
        val draft = draftOf(lift(null, hold()))
        val result = reducer.reduce(draft, WorkoutCommand.CompleteStopwatch, t0)
        assertEquals(ReduceResult(draft, WorkoutEffect.None), result)
    }

    @Test
    fun cardioRestsAfterTheStopwatchNotWhenItStarts() {
        val draft = draftOf(rower(), lift(null, work()))
        val started = startStopwatch(draft, 0, 0)
        assertEquals(RestState.Idle, started.draft.rest)
        val stopped = reducer.reduce(started.draft, WorkoutCommand.CompleteStopwatch, t0.plusSeconds(300))
        assertEquals(
            300,
            stopped.draft
                .set(0, 0)
                .cardio
                ?.durationS,
        )
        assertTrue(stopped.draft.set(0, 0).done)
        // Stored rest is 0 on a work set, so the default applies.
        assertEquals(WorkoutEffect.RestStarted(t0.plusSeconds(300 + 120), 120), stopped.effect)
    }

    @Test
    fun skipRestIdles() {
        val running = toggle(draftOf(lift(null, work())), 0, 0).draft
        val result = reducer.reduce(running, WorkoutCommand.SkipRest, t0)
        assertEquals(RestState.Idle, result.draft.rest)
        assertEquals(WorkoutEffect.RestSkipped, result.effect)
    }

    @Test
    fun finishWithNothingDoneIsRefusedAndKeepsTheDraft() {
        val draft = draftOf(lift(null, work()))
        assertEquals(ReduceResult(draft, WorkoutEffect.FinishRefused), reducer.reduce(draft, WorkoutCommand.Finish, t0))
    }

    @Test
    fun finishWithOnlyWarmupsDoneStillReturnsABody() {
        val draft = draftOf(lift(null, warm(done = true), work()))
        val effect = assertIs<WorkoutEffect.ReadyToPost>(reducer.reduce(draft, WorkoutCommand.Finish, t0).effect)
        assertEquals(
            listOf(NewSet(10, 20.0, null, null, null, warmup = true)),
            effect.body.exercises
                .single()
                .warmupSets,
        )
        assertEquals(
            emptyList(),
            effect.body.exercises
                .single()
                .sets,
        )
    }

    @Test
    fun finishBodyKeepsDoneSetsOnlyAndTheDraftsRequestId() {
        val bench = lift(3, warm(done = true), work(done = true, reps = 5, weightKg = null), work(), name = "Bank")
        val plank =
            DraftExercise(
                fixtureId("e"),
                "plank",
                "Plank",
                ExerciseKind.Strength,
                ExerciseMeasure.Time,
                null,
                listOf(hold(seconds = 40).copy(done = true, weightKg = 10.0)),
                null,
            )
        val row = rower().let { it.copy(sets = it.sets.map { set -> set.copy(done = true) }) }
        val skipped = lift(null, work())
        val draft = draftOf(bench, plank, row, skipped, planId = "plan-1")

        val result = reducer.reduce(draft, WorkoutCommand.Finish, t0)
        assertEquals(draft, result.draft)
        val body = assertIs<WorkoutEffect.ReadyToPost>(result.effect).body
        assertEquals(
            NewStrengthSession(
                clientRequestId = "app-1",
                performedOn = CalendarDate("2026-12-02"),
                notes = "Push",
                exercises =
                    listOf(
                        NewSessionExercise(
                            "ex",
                            null,
                            3,
                            warmupSets = listOf(NewSet(10, 20.0, null, null, null, warmup = true)),
                            sets = listOf(NewSet(5, 0.0, null, null, null, warmup = false)),
                        ),
                        NewSessionExercise(
                            "plank",
                            null,
                            null,
                            emptyList(),
                            listOf(NewSet(1, 10.0, 40, null, null, warmup = false)),
                        ),
                        NewSessionExercise(
                            "rower",
                            null,
                            null,
                            emptyList(),
                            listOf(NewSet(1, 0.0, 600, null, 5, warmup = false)),
                        ),
                    ),
            ),
            body,
        )
    }

    @Test
    fun freeWorkoutHasNoNotes() {
        val draft = draftOf(lift(null, work(done = true)))
        assertNull(reducer.newWorkout(draft)?.notes)
    }

    @Test
    fun discardAndMarkPostedLeaveTheDraftToTheStore() {
        val draft = draftOf(lift(null, work(done = true)))
        assertEquals(ReduceResult(draft, WorkoutEffect.Discarded), reducer.reduce(draft, WorkoutCommand.Discard, t0))
        val posted = reducer.reduce(draft, WorkoutCommand.MarkPosted, t0)
        assertEquals(ReduceResult(draft, WorkoutEffect.DraftCleared), posted)
    }

    private fun planSet(
        number: Int,
        reps: Int,
        durationS: Int? = null,
        warmup: Boolean = false,
    ) = PlanSet("p$number", number, reps, 40.0, 75, durationS, if (durationS == null) null else 1000, null, warmup)

    private fun planExercise(
        id: String,
        measure: ExerciseMeasure,
        warmups: List<PlanSet>,
        sets: List<PlanSet>,
        superset: Int? = null,
    ) = PlanExercise("pe-$id", id, id, null, "$id shown", measure, 1, "note", superset, warmups, sets)

    private val plan =
        Plan(
            "plan-1",
            null,
            CalendarDate("2026-12-02"),
            "Push",
            null,
            PlanStatus.Planned,
            null,
            listOf(
                planExercise(
                    "bench",
                    ExerciseMeasure.Reps,
                    warmups = listOf(planSet(1, 10, warmup = true)),
                    sets = listOf(planSet(2, 5)),
                    superset = 2,
                ),
                planExercise(
                    "plank",
                    ExerciseMeasure.Time,
                    warmups = emptyList(),
                    sets = listOf(planSet(1, 3, durationS = 45), planSet(2, 3)),
                ),
                planExercise("rower", ExerciseMeasure.Reps, emptyList(), listOf(planSet(1, 1, durationS = 600))),
            ),
            "c",
            "u",
            null,
            null,
        )

    @Test
    fun fromPlanCopiesWarmupsThenWorkSetsOpenWithFreshIds() {
        var n = 0
        val counted = DefaultWorkoutReducer(newId = { LocalId("id-${n++}") })

        val draft = counted.fromPlan(plan, CalendarDate("2026-12-03"), "app-9", t0)

        assertEquals("app-9", draft.clientRequestId)
        assertEquals("plan-1", draft.planId)
        assertEquals("Push", draft.title)
        assertEquals(CalendarDate("2026-12-03"), draft.performedOn)
        assertEquals(t0, draft.startedAt)
        assertEquals(HealthRecorder.Off, draft.recorder)
        assertEquals(RestState.Idle, draft.rest)
        assertNull(draft.stopwatch)

        val ids = draft.exercises.flatMap { e -> listOf(e.id) + e.sets.map { it.id } }
        assertEquals(ids.distinct(), ids)
        assertTrue(draft.exercises.flatMap { it.sets }.none { it.done })

        val bench = draft.exercises[0]
        assertEquals(listOf(true, false), bench.sets.map { it.warmup })
        assertEquals(listOf(10, 5), bench.sets.map { it.reps })
        assertEquals("bench shown", bench.name)
        assertEquals(2, bench.superset)
        assertEquals(ExerciseKind.Strength, bench.kind)

        val plank = draft.exercises[1]
        assertEquals(listOf(45, 30), plank.sets.map { it.holdSeconds })
        assertEquals(listOf(1, 1), plank.sets.map { it.reps })
        assertTrue(plank.sets.all { it.cardio == null })

        val rowerSet = draft.exercises[2].sets.single()
        assertEquals(CardioInterval(600, null, 1000), rowerSet.cardio)
        assertNull(rowerSet.holdSeconds)
        assertEquals(ExerciseKind.Cardio, draft.exercises[2].kind)
    }

    @Test
    fun freeIsEmptyWithTheGivenTitle() {
        val draft = reducer.free(CalendarDate("2026-12-03"), "app-2", "Freies Training", t0)
        assertEquals(emptyList(), draft.exercises)
        assertEquals("Freies Training", draft.title)
        assertNull(draft.planId)
        assertEquals(t0, draft.startedAt)
        assertEquals(HealthRecorder.Off, draft.recorder)
        assertNull(reducer.newWorkout(draft))
    }
}
