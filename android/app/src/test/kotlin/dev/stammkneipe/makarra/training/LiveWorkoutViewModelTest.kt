package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutEffect
import dev.stammkneipe.makarra.ui.training.LiveState
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel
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
import kotlin.test.assertTrue

/** Issue #155 acceptance with a memory [MemoryDraftStore] and the real [DefaultWorkoutReducer]. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still marked experimental.
class LiveWorkoutViewModelTest {
    private val store = MemoryDraftStore()
    private val clock = TestClock()
    private val effects = RecordingEffects()
    private val today = CalendarDate("2026-12-08")

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun model() = LiveWorkoutViewModel(store, DefaultWorkoutReducer(), clock, effects)

    private fun LiveWorkoutViewModel.draft(): WorkoutDraft = assertIs<LiveState.Active>(state.value).draft

    @Test
    fun withoutADraftTheScreenIsIdle() {
        assertEquals(LiveState.Idle(), model().state.value)
    }

    @Test
    fun freeStartPersistsADraftWithAFreshAppId() {
        val model = model()
        model.startFree("Freies Training", today)

        val saved = assertNotNull(store.draft)
        assertTrue(saved.clientRequestId.startsWith("app-"), saved.clientRequestId)
        assertEquals("Freies Training", saved.title)
        assertEquals(today, saved.performedOn)
        assertEquals(clock.now, saved.startedAt)
        assertEquals(saved, model.draft())
    }

    @Test
    fun twoStartsGiveTwoIds() {
        model().startFree("A", today)
        val first = assertNotNull(store.draft).clientRequestId
        store.draft = null
        model().startFree("B", today)
        assertTrue(first != assertNotNull(store.draft).clientRequestId)
    }

    @Test
    fun aSecondStartIsRefused() {
        val model = model()
        model.startFree("A", today)
        val first = store.draft
        model.startFree("B", today)
        assertEquals(first, store.draft)
        assertEquals(1, store.saves)
    }

    @Test
    fun toggleMarksTheSetDoneSavesAndStartsRest() {
        val model = model()
        model.startFree("A", today)
        model.addExercise(exercise())
        val exercise = model.draft().exercises.single()

        model.toggle(exercise.id, exercise.sets[0].id)

        val saved = assertNotNull(store.draft)
        assertEquals(true, saved.exercises[0].sets[0].done)
        assertEquals(saved, model.draft())
        assertEquals(RestState.Running(clock.now.plusSeconds(120), 120), saved.rest)
        assertEquals(WorkoutEffect.RestStarted(clock.now.plusSeconds(120), 120), effects.effects.last())
    }

    @Test
    fun aNewViewModelReloadsTheDraft() {
        val first = model()
        first.startFree("A", today)
        first.addExercise(exercise())
        val exercise = first.draft().exercises.single()
        first.toggle(exercise.id, exercise.sets[0].id)

        val second = model()

        assertEquals(store.draft, second.draft())
        assertEquals(
            true,
            second
                .draft()
                .exercises[0]
                .sets[0]
                .done,
        )
    }

    @Test
    fun bikeExercisesCannotBeAdded() {
        val model = model()
        model.startFree("A", today)
        val saves = store.saves

        model.addExercise(exercise("bike", kind = ExerciseKind.Bike))

        assertEquals(emptyList(), model.draft().exercises)
        assertEquals(saves, store.saves)
    }

    @Test
    fun editReplacesRepsAndWeight() {
        val model = model()
        model.startFree("A", today)
        model.addExercise(exercise())
        val exercise = model.draft().exercises.single()

        model.edit(exercise.id, exercise.sets[0].id, reps = 5, weightKg = 82.5)

        val set = assertNotNull(store.draft).exercises[0].sets[0]
        assertEquals(5, set.reps)
        assertEquals(82.5, set.weightKg)
    }

    @Test
    fun aNegativeWeightKeepsThePreviousValue() {
        val model = model()
        model.startFree("A", today)
        model.addExercise(exercise())
        val exercise = model.draft().exercises.single()
        model.edit(exercise.id, exercise.sets[0].id, reps = 8, weightKg = 60.0)

        model.edit(exercise.id, exercise.sets[0].id, reps = 8, weightKg = -2.5)

        assertEquals(60.0, assertNotNull(store.draft).exercises[0].sets[0].weightKg)
    }

    @Test
    fun actionsWithoutADraftDoNothing() {
        val model = model()
        model.addExercise(exercise())
        assertNull(store.draft)
        assertEquals(0, store.saves)
    }
}
