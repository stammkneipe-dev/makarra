package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.WorkoutDraft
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

/** The new live exercise menu actions reach the draft and the stored copy. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still marked experimental.
class LiveMenuViewModelTest {
    private val store = MemoryDraftStore()
    private val clock = TestClock()
    private val today = CalendarDate("2026-12-08")

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun model(): LiveWorkoutViewModel =
        LiveWorkoutViewModel(store, DefaultWorkoutReducer(), clock, RecordingEffects()).also {
            it.startFree("Frei", today)
            it.addExercise(exercise("bench"))
        }

    private fun LiveWorkoutViewModel.draft(): WorkoutDraft = assertIs<LiveState.Active>(state.value).draft

    @Test
    fun addWorkSetAndWarmupSetSaveToTheStore() {
        val model = model()
        val bench = model.draft().exercises[0]

        model.addWorkSet(bench.id)

        assertEquals(2, assertNotNull(store.draft).exercises[0].sets.count { !it.warmup })

        model.addWarmupSet(bench.id)

        val sets = assertNotNull(store.draft).exercises[0].sets
        assertEquals(1, sets.count { it.warmup })
        assertEquals(true, sets.first().warmup)
        assertEquals(60, sets.first().restSeconds)
    }

    @Test
    fun setRestSavesTheClampedRest() {
        val model = model()
        val bench = model.draft().exercises[0]

        model.setRest(bench.id, 165)

        assertEquals(165, assertNotNull(store.draft).exercises[0].sets[0].restSeconds)
        model.setRest(bench.id, 5_000)
        assertEquals(900, assertNotNull(store.draft).exercises[0].sets[0].restSeconds)
    }

    @Test
    fun copyPreviousAndToggleWarmupReachTheStore() {
        val model = model()
        val bench = model.draft().exercises[0]
        val first = bench.sets[0]
        model.edit(bench.id, first.id, reps = 5, weightKg = 80.0)
        model.toggle(bench.id, first.id)
        model.addWorkSet(bench.id)
        val second =
            model
                .draft()
                .exercises[0]
                .sets
                .last()

        model.copyPrevious(bench.id, second.id)

        val copied = assertNotNull(store.draft).exercises[0].sets.last()
        assertEquals(5, copied.reps)
        assertEquals(80.0, copied.weightKg)

        model.toggleWarmup(bench.id, second.id)
        assertEquals(
            true,
            assertNotNull(store.draft)
                .exercises[0]
                .sets
                .first { it.warmup }
                .warmup,
        )
    }

    @Test
    fun moveExerciseChangesTheOrderAndKeepsTheDraft() {
        val model = model()
        model.addExercise(exercise("row"))
        val second = model.draft().exercises[1]

        model.moveExercise(second.id, ExerciseMove.Top)

        assertEquals(listOf("row", "bench"), assertNotNull(store.draft).exercises.map { it.exerciseId })
        assertEquals(
            "row",
            model
                .draft()
                .exercises
                .first()
                .exerciseId,
        )
    }
}
