package dev.stammkneipe.makarra.ui.planning

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.TestClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The plan list follows the displayed week, not just today through six days. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class PlanWeekRangeTest {
    private val api = PlanningFakeApi()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun loadOfADisplayedWeekKeepsAPlanBeyondSixDays() =
        runTest {
            val model = PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()) {}, TestClock())
            api.plansReply = { listOf(plan("far", "2026-12-24")) }

            model.load(PlanRange(CalendarDate("2026-12-21"), CalendarDate("2026-12-27")))

            assertEquals("plans 2026-12-21 2026-12-27", api.calls.first())
            val plans = assertIs<Load.Ready<List<Plan>>>(model.state.value.plans)
            assertEquals(listOf("far"), plans.value.map { it.id })
            assertEquals(PlanRange(CalendarDate("2026-12-21"), CalendarDate("2026-12-27")), model.state.value.range)
        }

    @Test
    fun theMirrorOfTheDisplayedWeekSurvivesAnOfflineLoad() =
        runTest {
            // A past week the server cannot refresh: the mirror of exactly that week stays visible.
            val mirror =
                object : PlanningMirror {
                    override suspend fun refreshPlans(
                        from: CalendarDate,
                        to: CalendarDate,
                    ): Unit = throw ApiFailure.Network(IOException("offline"))

                    override suspend fun plans(): List<Plan> = listOf(plan("past", "2026-11-30"))

                    override suspend fun refreshTemplates() = Unit

                    override suspend fun templates() = emptyList<Template>()

                    override suspend fun refreshEndurance(
                        from: CalendarDate,
                        to: CalendarDate,
                    ) = Unit

                    override suspend fun endurancePlans() = emptyList<dev.stammkneipe.makarra.model.EndurancePlan>()
                }
            val model = PlanListViewModel(api, mirror, planningQueue(MemoryOutbox()) {}, TestClock())

            model.load(PlanRange(CalendarDate("2026-11-30"), CalendarDate("2026-12-06")))

            val plans = assertIs<Load.Ready<List<Plan>>>(model.state.value.plans)
            assertEquals(listOf("past"), plans.value.map { it.id })
            assertTrue(model.state.value.offline)
        }

    @Test
    fun pagingToAnotherWeekDropsTheOldRowsWhileItLoads() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            var blocked = false
            val mirror =
                object : PlanningMirror {
                    override suspend fun refreshPlans(
                        from: CalendarDate,
                        to: CalendarDate,
                    ) {
                        if (blocked) gate.await()
                    }

                    override suspend fun plans(): List<Plan> = listOf(plan("old", "2026-12-08"))

                    override suspend fun refreshTemplates() = Unit

                    override suspend fun templates() = emptyList<Template>()

                    override suspend fun refreshEndurance(
                        from: CalendarDate,
                        to: CalendarDate,
                    ) = Unit

                    override suspend fun endurancePlans() = emptyList<dev.stammkneipe.makarra.model.EndurancePlan>()
                }
            val model = PlanListViewModel(api, mirror, planningQueue(MemoryOutbox()) {}, TestClock())
            model.load(PlanRange(CalendarDate("2026-12-07"), CalendarDate("2026-12-13")))
            assertEquals(listOf("old"), assertIs<Load.Ready<List<Plan>>>(model.state.value.plans).value.map { it.id })

            blocked = true
            val job = launch { model.load(PlanRange(CalendarDate("2026-12-14"), CalendarDate("2026-12-20"))) }
            runCurrent()

            // The new week is on screen but not loaded: the old week's card must not show under it.
            assertIs<Load.Loading>(model.state.value.plans)
            gate.complete(Unit)
            job.join()
        }
}
