package dev.stammkneipe.makarra.ui.planning

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.TestClock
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

/** Endurance units are mirrored like plans, so offline the Heute and Plan cards keep their cached units. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class PlanningOfflineEnduranceTest {
    private val api = PlanningFakeApi()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun offlineKeepsTheMirroredEndurancePlansForTodayAndPlan() =
        runTest {
            val mirror = PlanningFakeMirror(api)
            val model =
                PlanListViewModel(
                    api,
                    mirror,
                    planningQueue(MemoryOutbox()) {},
                    TestClock(Instant.parse("2026-12-09T08:00:00Z")),
                )
            api.enduranceReply = { listOf(endurancePlan("e1", "2026-12-09")) }
            model.load()

            api.enduranceReply = { throw ApiFailure.Network(IOException("offline")) }
            model.load()

            val endurance = assertIs<Load.Ready<List<EndurancePlan>>>(model.state.value.endurancePlans)
            assertEquals(listOf("e1"), endurance.value.map { it.id })
            assertTrue(model.state.value.offline)
        }
}
