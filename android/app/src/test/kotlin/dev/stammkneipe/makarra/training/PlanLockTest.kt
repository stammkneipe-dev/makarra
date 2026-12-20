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
import kotlinx.coroutines.CompletableDeferred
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The server lock of a planned workout: capability-gated, bound to one started_at, never unbound. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class ServerPlanLockTest {
    private val api = PlanningFakeApi()
    private val queued = mutableListOf<Pair<String, String>>()
    private val lock =
        ServerPlanLock(api, { api.planEditingReply() }, queueCancel = { id, at -> queued += id to at })
    private val startedAt = "2026-12-09T17:00:00Z"
    private val editing = PlanEditing(start = true, cancel = true)

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun anOldServerGetsNeitherStartNorCancel() =
        runTest {
            api.planEditingReply = { null }

            assertNull(lock.started("p1"))
            lock.discarded("p1", startedAt)

            assertTrue(api.started.isEmpty())
            assertTrue(api.cancelled.isEmpty())
        }

    @Test
    fun startReturnsTheBindingAndCancelSendsIt() =
        runTest {
            api.planEditingReply = { editing }
            api.planStartReply = { plan(it, "2026-12-09").copy(startedAt = startedAt) }

            val at = requireNotNull(lock.started("p1"))
            lock.discarded("p1", at)

            assertEquals(startedAt, at)
            assertEquals(listOf<Pair<String, String?>>("p1" to startedAt), api.cancelBindings)
            assertTrue(queued.isEmpty())
        }

    @Test
    fun anUnboundCancelIsNeitherSentNorQueued() =
        runTest {
            api.planEditingReply = { editing }

            lock.discarded("p1", null)

            assertTrue(api.cancelled.isEmpty())
            assertTrue(queued.isEmpty())
        }

    @Test
    fun anOfflineStartIsNotQueued() =
        runTest {
            api.planEditingReply = { editing }
            api.planStartReply = { throw ApiFailure.Network(IOException("offline")) }

            assertNull(lock.started("p1"))

            assertTrue(queued.isEmpty())
        }

    @Test
    fun anOfflineCancelIsQueuedWithItsBinding() =
        runTest {
            api.planEditingReply = { editing }
            api.planCancelReply = { throw ApiFailure.Network(IOException("offline")) }

            lock.discarded("p1", startedAt)

            assertEquals(listOf("p1" to startedAt), queued)
        }

    @Test
    fun aStaleCancelIsNotQueuedAgain() =
        runTest {
            api.planEditingReply = { editing }
            api.planCancelReply = {
                throw ApiFailure.Conflict(ErrorBody(ErrorCode.Conflict, "A newer session holds it.", null))
            }

            lock.discarded("p1", startedAt)

            assertTrue(queued.isEmpty())
        }
}

/** The live workout serializes start and discard and cancels only the session the start bound. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class LivePlanLockTest {
    private val store = MemoryDraftStore()
    private val today = CalendarDate("2026-12-08")
    private val startedAt = "2026-12-08T17:00:00Z"

    private class RecordingLock(
        private val startedAt: String? = "2026-12-08T17:00:00Z",
    ) : PlanLock {
        val calls = mutableListOf<String>()

        override suspend fun started(planId: String): String? {
            calls += "start $planId"
            return startedAt
        }

        override suspend fun discarded(
            planId: String,
            startedAt: String?,
        ) {
            calls += "cancel $planId $startedAt"
        }
    }

    /** A start that answers only when the test opens the gate, so a discard can race it. */
    private class GatedLock : PlanLock {
        val gate = CompletableDeferred<String>()
        val calls = mutableListOf<String>()

        override suspend fun started(planId: String): String? {
            calls += "start"
            return gate.await().also { calls += "bound" }
        }

        override suspend fun discarded(
            planId: String,
            startedAt: String?,
        ) {
            calls += "cancel $startedAt"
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
    fun discardingReleasesTheBoundLock() =
        runTest {
            val lock = RecordingLock(startedAt)
            val model = model(lock)
            model.startPlan(planned(), today)

            model.discard()

            assertEquals(listOf("start p1", "cancel p1 $startedAt"), lock.calls)
        }

    @Test
    fun aDiscardWithoutAStartAnswerDoesNotCancel() =
        runTest {
            val lock = RecordingLock(startedAt = null)
            val model = model(lock)
            model.startPlan(planned(), today)

            model.discard()

            assertEquals(listOf("start p1"), lock.calls)
        }

    @Test
    fun aDiscardRacingAStartWaitsForTheBinding() =
        runTest {
            val lock = GatedLock()
            val model = model(lock)
            model.startPlan(planned(), today)

            model.discard()
            assertEquals(listOf("start"), lock.calls)

            lock.gate.complete("session-1")

            assertEquals(listOf("start", "bound", "cancel session-1"), lock.calls)
        }

    @Test
    fun finishingDoesNotReleaseTheLock() =
        runTest {
            val lock = RecordingLock(startedAt)
            val model = model(lock)
            model.startPlan(planned(), today)

            model.finish()

            assertEquals(listOf("start p1"), lock.calls)
        }
}
