package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.FloatingAction
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.floatingAction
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
import kotlin.test.assertTrue

/** iOS parity of the live workout: weight prefill (#125), the floating action (#227), and the posted id. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still marked experimental.
class LiveParityViewModelTest {
    private val store = MemoryDraftStore()
    private val clock = TestClock()
    private val today = CalendarDate("2026-12-08")
    private val asked = mutableListOf<String>()
    private var hints = mapOf("bench" to 62.5, "row" to 50.0)

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun model(finisher: Finisher? = null) =
        LiveWorkoutViewModel(
            store,
            DefaultWorkoutReducer(),
            clock,
            RecordingEffects(),
            finisher = finisher,
            suggestedWeight = { id ->
                asked += id
                hints[id]
            },
        )

    private fun LiveWorkoutViewModel.draft(): WorkoutDraft = assertIs<LiveState.Active>(state.value).draft

    @Test
    fun anAddedExerciseGetsTheSuggestedWeightInEveryWorkSet() {
        val model = model()
        model.startFree("Frei", today)
        model.addExercise(exercise("bench"))

        assertEquals(
            listOf(62.5),
            model
                .draft()
                .exercises[0]
                .sets
                .map { it.weightKg }
                .distinct(),
        )
        assertEquals(store.draft, model.draft())
    }

    @Test
    fun aBuiltSessionIsPrefilledOnStart() {
        val model = model()
        model.startWith(listOf(exercise("bench"), exercise("row"), exercise("squat")), "Frei", today)

        val weights = model.draft().exercises.map { e -> e.sets.firstOrNull()?.weightKg }
        assertEquals(listOf(62.5, 50.0, null), weights)
        assertEquals(listOf("bench", "row", "squat"), asked)
    }

    @Test
    fun aSwapAsksForTheNewExerciseAndFillsIt() {
        val model = model()
        model.startFree("Frei", today)
        hints = emptyMap()
        model.addExercise(exercise("bench"))
        hints = mapOf("row" to 50.0)

        model.swapExercise(model.draft().exercises[0].id, exercise("row"))

        val swapped = model.draft().exercises[0]
        assertEquals("row", swapped.exerciseId)
        assertEquals(listOf(50.0), swapped.sets.map { it.weightKg }.distinct())
    }

    @Test
    fun aSwapReplacesTheCarriedWeightWithTheNewHint() {
        val model = model()
        model.startFree("Frei", today)
        hints = mapOf("bench" to 75.0)
        model.addExercise(exercise("bench"))
        hints = mapOf("row" to 30.0)

        model.swapExercise(model.draft().exercises[0].id, exercise("row"))

        val swapped = model.draft().exercises[0]
        assertEquals("row", swapped.exerciseId)
        assertEquals(listOf(30.0), swapped.sets.map { it.weightKg }.distinct())
    }

    @Test
    fun aSwapWithoutAHintClearsTheCarriedWeight() {
        val model = model()
        model.startFree("Frei", today)
        hints = mapOf("bench" to 75.0)
        model.addExercise(exercise("bench"))
        hints = emptyMap()

        model.swapExercise(model.draft().exercises[0].id, exercise("row"))

        val swapped = model.draft().exercises[0]
        assertEquals("row", swapped.exerciseId)
        assertEquals(listOf<Double?>(null), swapped.sets.map { it.weightKg }.distinct())
    }

    @Test
    fun aSplitSwapFillsOpenSetsAndKeepsDoneWeights() {
        val model = model()
        model.startFree("Frei", today)
        hints = mapOf("bench" to 75.0)
        model.startFree("Frei", today)
        model.addExercise(exercise("bench"))
        val bench = model.draft().exercises[0].id
        model.addWorkSet(bench)
        model.addWorkSet(bench)
        model.perform(model.draft().floatingAction)
        hints = mapOf("row" to 30.0)

        model.swapExercise(model.draft().exercises[0].id, exercise("row"))

        assertEquals(
            listOf(75.0),
            model
                .draft()
                .exercises[0]
                .sets
                .map { it.weightKg },
        )
        assertEquals(
            listOf(30.0),
            model
                .draft()
                .exercises[1]
                .sets
                .map { it.weightKg }
                .distinct(),
        )
    }

    @Test
    fun aTypedWeightIsNeverOverwrittenAndBodyweightFillsNothing() {
        val model = model()
        model.startFree("Frei", today)
        hints = emptyMap()
        model.addExercise(exercise("bench"))
        val bench = model.draft().exercises[0]
        model.edit(bench.id, bench.sets[0].id, 8, 40.0)
        hints = mapOf("bench" to 62.5, "dip" to 0.0)

        // An exercise with a typed weight does not need one; the bodyweight hint of 0 kg leaves the sets empty.
        model.addExercise(exercise("dip"))

        assertEquals(
            40.0,
            model
                .draft()
                .exercises[0]
                .sets[0]
                .weightKg,
        )
        assertEquals(
            listOf<Double?>(null),
            model
                .draft()
                .exercises[1]
                .sets
                .map { it.weightKg }
                .distinct(),
        )
        assertTrue("bench" !in asked.drop(1))
    }

    @Test
    fun theBarTicksTheNextSetAndAStaleTapDoesNothing() {
        val model = model()
        model.startFree("Frei", today)
        model.addExercise(exercise("bench"))
        val first = assertIs<FloatingAction.CompleteNext>(model.draft().floatingAction)

        model.perform(first)
        assertEquals(
            true,
            model
                .draft()
                .exercises[0]
                .sets[0]
                .done,
        )

        // The same action again, as from a double tap: the draft moved on, nothing is unchecked.
        model.perform(first)
        assertEquals(
            true,
            model
                .draft()
                .exercises[0]
                .sets[0]
                .done,
        )
        assertEquals(
            1,
            model
                .draft()
                .exercises[0]
                .sets
                .count { it.done },
        )
    }

    @Test
    fun theBarStartsAndStopsAHoldsStopwatch() {
        val model = model()
        model.startFree("Frei", today)
        model.addExercise(exercise("plank", measure = dev.stammkneipe.makarra.model.ExerciseMeasure.Time))

        model.perform(model.draft().floatingAction)
        assertEquals(FloatingAction.StopStopwatch, model.draft().floatingAction)
        clock.advance(30)
        model.perform(FloatingAction.StopStopwatch)

        assertEquals(
            true,
            model
                .draft()
                .exercises[0]
                .sets[0]
                .done,
        )
    }

    @Test
    fun thePostedSessionCarriesTheServerIdSoItCanBecomeATemplate() {
        val finisher =
            object : Finisher {
                override suspend fun finish(): FinishOutcome {
                    store.save(null)
                    return FinishOutcome.Posted
                }

                override suspend fun discard() = store.save(null)

                override fun takePlanNotice(): String? = null

                override fun takePostedSessionId(): String = "srv-1"
            }
        val model = model(finisher)
        model.startFree("Frei", today)
        model.addExercise(exercise("bench"))
        model.perform(model.draft().floatingAction)

        model.finish()

        val posted = assertIs<LiveState.Posted>(model.state.value)
        assertEquals("srv-1", posted.session.id)
        assertTrue(posted.savedOnServer)
    }
}
