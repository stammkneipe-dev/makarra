package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutEffect
import dev.stammkneipe.makarra.ui.training.LiveState
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel
import dev.stammkneipe.makarra.ui.training.StopwatchPhase
import dev.stammkneipe.makarra.ui.training.shownSeconds
import dev.stammkneipe.makarra.ui.training.stopwatchPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Issue #157 acceptance through [LiveWorkoutViewModel], plus the cue through [WorkoutEffects]. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still marked experimental.
class StopwatchTest {
    private val store = MemoryDraftStore()
    private val clock = TestClock()
    private val scheduler = FakeScheduler()
    private val effects = WorkoutEffects(RestAlarm(scheduler), FakeService(), clock)

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun started(
        kind: ExerciseKind,
        measure: ExerciseMeasure = ExerciseMeasure.Reps,
    ): LiveWorkoutViewModel {
        val model = LiveWorkoutViewModel(store, DefaultWorkoutReducer(), clock, effects)
        model.startFree("Frei", CalendarDate("2026-12-08"))
        model.addExercise(exercise("e", kind, measure))
        return model
    }

    private fun LiveWorkoutViewModel.draft(): WorkoutDraft = assertIs<LiveState.Active>(state.value).draft

    private fun LiveWorkoutViewModel.startFirst() {
        val exercise = draft().exercises[0]
        startStopwatch(exercise.id, exercise.sets[0].id)
    }

    @Test
    fun aTimeSetStoresNinetySecondsAndIsDone() {
        val model = started(ExerciseKind.Strength, ExerciseMeasure.Time)
        model.startFirst()
        clock.advance(90)
        model.completeStopwatch()

        val set = assertNotNull(store.draft).exercises[0].sets[0]
        assertEquals(90, set.holdSeconds)
        assertEquals(true, set.done)
        assertNull(store.draft?.stopwatch)
    }

    @Test
    fun aCardioSetStoresTheDuration() {
        val model = started(ExerciseKind.Cardio)
        model.startFirst()
        clock.advance(90)
        model.completeStopwatch()

        val set = assertNotNull(store.draft).exercises[0].sets[0]
        assertEquals(90, set.cardio?.durationS)
        assertEquals(true, set.done)
    }

    @Test
    fun aSecondStartIsIgnored() {
        val model = started(ExerciseKind.Strength, ExerciseMeasure.Time)
        model.addExercise(exercise("plank", ExerciseKind.Strength, ExerciseMeasure.Time))
        model.startFirst()
        val first = assertNotNull(model.draft().stopwatch)
        clock.advance(10)
        val other = model.draft().exercises[1]

        model.startStopwatch(other.id, other.sets[0].id)

        assertEquals(first, model.draft().stopwatch)
        assertEquals(StopwatchPhase.Ready(canStart = false), stopwatchPhase(other.sets[0], first))
    }

    @Test
    fun completeWithoutAStopwatchIsANoOp() {
        val model = started(ExerciseKind.Strength, ExerciseMeasure.Time)
        val before = model.draft()
        model.completeStopwatch()
        assertEquals(before, model.draft())
    }

    @Test
    fun theTargetCueIsScheduledThenReplacedByTheRest() {
        val model = started(ExerciseKind.Strength, ExerciseMeasure.Time)
        val begun = clock.now
        model.startFirst()
        assertEquals(mapOf(RestAlarm.ALARM_ID to begun.plusSeconds(30).toEpochMilli()), scheduler.alarms)

        clock.advance(40)
        model.completeStopwatch()

        // Completing cancels the cue; the set's rest now owns the one alarm.
        val rest = clock.now.plusSeconds(120).toEpochMilli()
        assertEquals(mapOf(RestAlarm.ALARM_ID to rest), scheduler.alarms)
    }

    @Test
    fun theStartEffectCarriesTheTarget() {
        val recorded = RecordingEffects()
        val model = LiveWorkoutViewModel(store, DefaultWorkoutReducer(), clock, recorded)
        model.startFree("Frei", CalendarDate("2026-12-08"))
        model.addExercise(exercise("e", ExerciseKind.Strength, ExerciseMeasure.Time))
        model.startFirst()
        val started = assertIs<WorkoutEffect.StopwatchStarted>(recorded.effects.last())
        assertEquals(30, started.targetSeconds)
    }

    @Test
    fun theRowCountsUpAndClamps() {
        val start = clock.now
        assertEquals(0, shownSeconds(start, start.minusSeconds(5)))
        assertEquals(90, shownSeconds(start, start.plusMillis(90_400)))
        assertEquals(36_000, shownSeconds(start, start.plusSeconds(50_000)))
    }
}
