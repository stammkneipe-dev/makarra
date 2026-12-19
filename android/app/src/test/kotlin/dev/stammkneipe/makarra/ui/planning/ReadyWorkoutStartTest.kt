package dev.stammkneipe.makarra.ui.planning

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ReadyWorkout
import dev.stammkneipe.makarra.model.WorkoutCategory
import dev.stammkneipe.makarra.training.MemoryOutbox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** "Fertige Trainings" (ADR-037): listed with the sources, one plan call for Berlin today, then a normal start. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class ReadyWorkoutStartTest {
    private val api = PlanningFakeApi()
    private val clock = { Instant.parse("2026-12-19T23:30:00Z") }
    private val deps = PlanningDeps(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()), clock, { "de" }) {}
    private val workout =
        ReadyWorkout(
            "zuhause-core-10",
            "Core 10 min",
            null,
            listOf(WorkoutCategory.Home, WorkoutCategory.Core),
            emptyList(),
            10,
            emptyList(),
        )

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun loadListsReadyWorkouts() =
        runTest {
            api.readyReply = { listOf(workout) }
            val model = PlanEditorViewModel(deps, "Training")
            model.loadTemplates()
            assertEquals(listOf(workout), model.state.value.ready.workouts)
            assertTrue("readyWorkouts de" in api.calls)
        }

    @Test
    fun choosingPlansForBerlinTodayAndStarts() =
        runTest {
            val model = PlanEditorViewModel(deps, "Training")
            model.chooseReady(workout)
            val (id, body) = api.plannedReady.single()
            assertEquals("zuhause-core-10", id)
            // 23:30 UTC is already the next day in Berlin.
            assertEquals(CalendarDate("2026-12-20"), body.plannedOn)
            assertTrue(body.clientRequestId.startsWith("app-"))
            val start = assertIs<PlanSheetStep.Start>(model.state.value.step)
            assertEquals("p-zuhause-core-10", start.plan.id)
        }

    @Test
    fun aFailureStaysOnTheSourceList() =
        runTest {
            api.planReadyReply = { _, _ -> throw ApiFailure.Network(IOException("offline")) }
            val model = PlanEditorViewModel(deps, "Training")
            model.chooseReady(workout)
            assertEquals(PlanSheetStep.Source, model.state.value.step)
            assertIs<ApiFailure.Network>(model.state.value.ready.failure)
            assertEquals(null, model.state.value.ready.planning)
        }
}
