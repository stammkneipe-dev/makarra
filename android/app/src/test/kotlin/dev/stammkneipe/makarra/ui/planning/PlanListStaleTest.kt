package dev.stammkneipe.makarra.ui.planning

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
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Kraft tab reloads its plans after a new Berlin day or a load older than an hour, never otherwise. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class PlanListStaleTest {
    private val api = PlanningFakeApi()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun aNewBerlinDayMovesTheNextPlanToToday() =
        runTest {
            // 23:30 in Berlin on the 8th (UTC+1); forty minutes later it is the 9th.
            val clock = TestClock(Instant.parse("2026-12-08T22:30:00Z"))
            val model = PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()) {}, clock)
            api.plansReply = { listOf(plan("a", "2026-12-09")) }
            assertFalse(model.plansStale())

            model.load()
            assertEquals(
                "2026-12-08",
                model.state.value.today
                    ?.iso,
            )
            assertFalse(model.plansStale())

            clock.advance(40 * 60)
            assertTrue(model.plansStale())
            model.load()
            assertEquals(
                "2026-12-09",
                model.state.value.today
                    ?.iso,
            )
            assertFalse(model.plansStale())
        }

    @Test
    fun aLoadOlderThanAnHourIsStaleOnTheSameDay() =
        runTest {
            val clock = TestClock(Instant.parse("2026-12-08T10:00:00Z"))
            val model = PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()) {}, clock)
            api.plansReply = { emptyList() }
            model.load()

            clock.advance(10 * 60)
            assertFalse(model.plansStale())

            clock.advance(51 * 60)
            assertTrue(model.plansStale())
            model.load()
            assertFalse(model.plansStale())
        }
}
