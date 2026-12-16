package dev.stammkneipe.makarra.training

import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.ui.training.LiveNotice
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Issue #158 through the ViewModel and the stored preference. */
@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still marked experimental.
class SupersetsAndWarmupsTest {
    private val store = MemoryDraftStore()
    private val clock = TestClock()
    private val alarms = FakeScheduler()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun model(prefs: TrainingPrefs = TrainingPrefs.Defaults) =
        LiveWorkoutViewModel(
            store,
            DefaultWorkoutReducer(),
            clock,
            WorkoutEffects(RestAlarm(alarms), FakeService(), clock),
            prefs,
        ).also { it.startFree("Frei", CalendarDate("2026-12-08")) }

    private fun LiveWorkoutViewModel.active(): LiveState.Active = assertIs<LiveState.Active>(state.value)

    private fun LiveWorkoutViewModel.draft(): WorkoutDraft = active().draft

    @Test
    fun linkedA1DoesNotStartRestOrAnAlarmWhileB1IsOpen() {
        val model = model()
        model.addExercise(exercise("bench"))
        model.addExercise(exercise("row"))
        model.linkWithNext(model.draft().exercises[0].id)
        val a = model.draft().exercises[0]

        model.toggle(a.id, a.sets[0].id)

        assertEquals(listOf(1, 1), assertNotNull(store.draft).exercises.map { it.superset })
        assertEquals(RestState.Idle, model.draft().rest)
        assertEquals(emptyMap(), alarms.alarms)
    }

    @Test
    fun aRefusedLinkLeavesTheDraftAndShowsTheEnglishMessageOnce() {
        val model = model()
        model.addExercise(exercise("bench"))
        model.addExercise(exercise("rower", kind = ExerciseKind.Cardio))
        val before = model.draft()

        model.linkWithNext(before.exercises[0].id)

        assertEquals(before, model.draft())
        assertEquals(LiveNotice.LinkRefused("Only strength exercises form a superset."), model.active().notice)
        model.dismissNotice()
        assertNull(model.active().notice)
    }

    @Test
    fun suggestOnAHundredKiloSetInsertsTheRamp() {
        val model = model()
        model.addExercise(exercise("squat"))
        val squat = model.draft().exercises[0]
        model.edit(squat.id, squat.sets[0].id, reps = 5, weightKg = 100.0)

        model.suggestWarmups(squat.id)

        val sets = assertNotNull(store.draft).exercises[0].sets
        assertEquals(listOf(20.0, 50.0, 70.0, 85.0, 100.0), sets.map { it.weightKg })
        assertEquals(listOf(true, true, true, true, false), sets.map { it.warmup })
    }

    @Test
    fun toggleWarmupGoesThroughTheStore() {
        val model = model()
        model.addExercise(exercise("bench"))
        val bench = model.draft().exercises[0]

        model.toggleWarmup(bench.id, bench.sets[0].id)

        assertEquals(true, assertNotNull(store.draft).exercises[0].sets[0].warmup)
    }

    @Test
    fun thePreferenceDefaultsToOff() =
        runTest {
            val prefs = SharedTrainingPrefs(ApplicationProvider.getApplicationContext())
            assertEquals(false, prefs.suggestWarmups())
            assertEquals(false, TrainingPrefs.Defaults.suggestWarmups())
            prefs.setSuggestWarmups(true)
            assertEquals(true, SharedTrainingPrefs(ApplicationProvider.getApplicationContext()).suggestWarmups())
        }

    @Test
    fun keepScreenOnDefaultsToOffAndPersists() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            val prefs = SharedTrainingPrefs(context)
            assertEquals(false, prefs.keepScreenOn())
            assertEquals(false, TrainingPrefs.Defaults.keepScreenOn())

            prefs.setKeepScreenOn(true)

            assertEquals(true, SharedTrainingPrefs(context).keepScreenOn())
            prefs.setKeepScreenOn(false)
            assertEquals(false, SharedTrainingPrefs(context).keepScreenOn())
        }

    @Test
    fun withThePreferenceOnAddingStillWorksWithoutAWeight() {
        val on =
            object : TrainingPrefs {
                override suspend fun suggestWarmups() = true

                override suspend fun setSuggestWarmups(on: Boolean) = Unit

                override suspend fun keepScreenOn() = false

                override suspend fun setKeepScreenOn(on: Boolean) = Unit
            }
        val model = model(on)
        model.addExercise(exercise("bench"))
        // A fresh exercise has no weight, so the ramp is empty and only the starter set is there.
        assertEquals(
            1,
            model
                .draft()
                .exercises[0]
                .sets.size,
        )
    }
}
