package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.ui.training.LiveState
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Issue #288 through the ViewModel: the effort edit reaches the draft and the stored copy. */
@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still marked experimental.
class SetEffortTest {
    private val store = MemoryDraftStore()
    private val clock = TestClock()
    private val alarms = FakeScheduler()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun model() =
        LiveWorkoutViewModel(
            store,
            DefaultWorkoutReducer(),
            clock,
            WorkoutEffects(RestAlarm(alarms), FakeService(), clock),
            TrainingPrefs.Defaults,
        ).also { it.startFree("Frei", CalendarDate("2026-12-08")) }

    private fun LiveWorkoutViewModel.draft(): WorkoutDraft = assertIs<LiveState.Active>(state.value).draft

    @Test
    fun theEffortEditReachesTheDraftAndTheStore() =
        runTest {
            val model = model()
            model.addExercise(exercise("bench"))
            val exercise = model.draft().exercises[0]
            val set = exercise.sets[0]

            model.editEffort(exercise.id, set.id, SetType.Failure, 9.5, 1)

            val edited = model.draft().exercises[0].sets[0]
            assertEquals(SetType.Failure, edited.setType)
            assertEquals(9.5, edited.rpe)
            assertEquals(1, edited.rir)
            assertEquals(
                edited,
                store.draft
                    ?.exercises
                    ?.get(0)
                    ?.sets
                    ?.get(0),
            )
        }

    @Test
    fun aDoneSetKeepsItsEffort() =
        runTest {
            val model = model()
            model.addExercise(exercise("bench"))
            val exercise = model.draft().exercises[0]
            val set = exercise.sets[0]
            model.toggle(exercise.id, set.id)

            model.editEffort(exercise.id, set.id, SetType.Drop, 8.0, 2)

            val done = model.draft().exercises[0].sets[0]
            assertEquals(SetType.Normal, done.setType)
            assertEquals(null, done.rpe)
        }
}
