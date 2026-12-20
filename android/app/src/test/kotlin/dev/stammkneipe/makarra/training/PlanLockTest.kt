package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanEditing
import dev.stammkneipe.makarra.ui.planning.PlanningFakeApi
import dev.stammkneipe.makarra.ui.planning.plan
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
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The server lock of a planned workout: capability-gated, idempotent, and queued only for a cancel. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class ServerPlanLockTest {
    private val api = PlanningFakeApi()
    private val queued = mutableListOf<String>()
    private val lock =
        ServerPlanLock(api, { api.planEditingReply() }, queueCancel = { queued += it })

    private val editing =
        PlanEditing(
            start = true,
            cancel = true,
        )

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun anOldServerGetsNeitherStartNorCancel() =
        runTest {
            api.planEditingReply = { null }

            lock.started("p1")
            lock.discarded("p1")

            assertTrue(api.started.isEmpty())
            assertTrue(api.cancelled.isEmpty())
        }

    @Test
    fun startAndCancelCallTheContract() =
        runTest {
            api.planEditingReply = { editing }

            lock.started("p1")
            lock.discarded("p1")

            assertEquals(listOf("p1"), api.started)
            assertEquals(listOf("p1"), api.cancelled)
            assertTrue(queued.isEmpty())
        }

    @Test
    fun anOfflineStartIsNotQueued() =
        runTest {
            api.planEditingReply = { editing }
            api.planStartReply = { throw ApiFailure.Network(IOException("offline")) }

            lock.started("p1")

            assertTrue(queued.isEmpty())
        }

    @Test
    fun anOfflineCancelIsQueuedSoTheLockDoesNotStay() =
        runTest {
            api.planEditingReply = { editing }
            api.planCancelReply = { throw ApiFailure.Network(IOException("offline")) }

            lock.discarded("p1")

            assertEquals(listOf("p1"), queued)
        }

    @Test
    fun aRefusedCancelIsNotQueued() =
        runTest {
            api.planEditingReply = { editing }
            api.planCancelReply = {
                throw ApiFailure.NotFound(ErrorBody(ErrorCode.NotFound, "gone", null))
            }

            lock.discarded("p1")

            assertTrue(queued.isEmpty())
        }
}

/** The live workout tells the lock when a planned unit starts, is discarded, or is finished. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class LivePlanLockTest {
    private val store = MemoryDraftStore()
    private val today = CalendarDate("2026-12-08")

    private class RecordingLock : PlanLock {
        val calls = mutableListOf<String>()

        override suspend fun started(planId: String) {
            calls += "start $planId"
        }

        override suspend fun discarded(planId: String) {
            calls += "cancel $planId"
        }
    }

    private class DiscardingFinisher(
        private val store: MemoryDraftStore,
    ) : Finisher {
        override suspend fun finish() = FinishOutcome.NothingToPost

        override suspend fun discard() = store.save(null)

        override fun takePlanNotice(): String? = null
    }

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun model(lock: PlanLock) =
        LiveWorkoutViewModel(
            store,
            DefaultWorkoutReducer(),
            TestClock(),
            RecordingEffects(),
            finisher = DiscardingFinisher(store),
            planLock = lock,
        )

    private fun planned(): Plan = plan("p1", today.iso)

    @Test
    fun startingAPlanSignalsTheLock() =
        runTest {
            val lock = RecordingLock()
            model(lock).startPlan(planned(), today)

            assertEquals(listOf("start p1"), lock.calls)
        }

    @Test
    fun discardingReleasesTheLock() =
        runTest {
            val lock = RecordingLock()
            val model = model(lock)
            model.startPlan(planned(), today)

            model.discard()

            assertEquals(listOf("start p1", "cancel p1"), lock.calls)
        }

    @Test
    fun finishingDoesNotReleaseTheLock() =
        runTest {
            val lock = RecordingLock()
            val model = model(lock)
            model.startPlan(planned(), today)

            model.finish()

            assertEquals(listOf("start p1"), lock.calls)
        }
}
