package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.data.CancelPlanPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanEditing
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.network.MakarraJson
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
import java.time.Instant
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

    private fun model(
        lock: PlanLock,
        drafts: DraftStore = store,
        prefs: TrainingPrefs = TrainingPrefs.Defaults,
    ) = LiveWorkoutViewModel(
        drafts,
        DefaultWorkoutReducer(),
        TestClock(),
        RecordingEffects(),
        prefs,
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

/** The planned chain waits for the accepted begin, so a suspended save or recorder cannot skip the start. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class PlannedStartRaceTest {
    private val today = CalendarDate("2026-12-08")

    private class RecordingLock : PlanLock {
        val calls = mutableListOf<String>()

        override suspend fun started(planId: String): String? {
            calls += "start $planId"
            return "at-1"
        }

        override suspend fun discarded(
            planId: String,
            startedAt: String?,
        ) {
            calls += "cancel $startedAt"
        }
    }

    /** Saves only after the test opens the gate, like a slow Room write. */
    private class GatedDraftStore : DraftStore {
        val gate = CompletableDeferred<Unit>()
        var draft: WorkoutDraft? = null

        override suspend fun load(): WorkoutDraft? = draft

        override suspend fun save(draft: WorkoutDraft?) {
            if (draft != null) gate.await()
            this.draft = draft
        }
    }

    /** The recorder read suspends until the test opens the gate. */
    private class GatedPrefs : TrainingPrefs {
        val gate = CompletableDeferred<Unit>()

        override suspend fun suggestWarmups() = false

        override suspend fun setSuggestWarmups(on: Boolean) = Unit

        override suspend fun keepScreenOn() = false

        override suspend fun setKeepScreenOn(on: Boolean) = Unit

        override suspend fun recorder(): HealthRecorder {
            gate.await()
            return HealthRecorder.Off
        }
    }

    private class Finisher : dev.stammkneipe.makarra.training.Finisher {
        override suspend fun finish() = FinishOutcome.NothingToPost

        override suspend fun discard() = Unit

        override fun takePlanNotice(): String? = null
    }

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun model(
        lock: PlanLock,
        drafts: DraftStore,
        prefs: TrainingPrefs = TrainingPrefs.Defaults,
    ) = LiveWorkoutViewModel(
        drafts,
        DefaultWorkoutReducer(),
        TestClock(),
        RecordingEffects(),
        prefs,
        finisher = Finisher(),
        planLock = lock,
    )

    private fun planned(): Plan = plan("p1", today.iso)

    @Test
    fun aSuspendedDraftSaveDelaysTheServerStart() =
        runTest {
            val lock = RecordingLock()
            val drafts = GatedDraftStore()
            model(lock, drafts).startPlan(planned(), today)

            assertEquals(emptyList(), lock.calls)

            drafts.gate.complete(Unit)

            assertEquals(listOf("start p1"), lock.calls)
        }

    @Test
    fun aSuspendedRecorderReadDelaysTheServerStart() =
        runTest {
            val lock = RecordingLock()
            val prefs = GatedPrefs()
            model(lock, MemoryDraftStore(), prefs).startPlan(planned(), today)

            assertEquals(emptyList(), lock.calls)

            prefs.gate.complete(Unit)

            assertEquals(listOf("start p1"), lock.calls)
        }
}

/** A restart of the same plan waits for the discard's cancel, so a late cancel cannot clear it. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class RestartDuringCancelTest {
    private val store = MemoryDraftStore()
    private val today = CalendarDate("2026-12-08")

    private class GatedLock : PlanLock {
        val cancelGate = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        private var sessions = 0

        override suspend fun started(planId: String): String? {
            sessions += 1
            calls += "start $sessions"
            return "at-$sessions"
        }

        override suspend fun discarded(
            planId: String,
            startedAt: String?,
        ) {
            calls += "cancel $startedAt"
            cancelGate.await()
            calls += "cancelled"
        }
    }

    private class Finisher(
        private val store: MemoryDraftStore,
    ) : dev.stammkneipe.makarra.training.Finisher {
        override suspend fun finish() = FinishOutcome.NothingToPost

        override suspend fun discard() = store.save(null)

        override fun takePlanNotice(): String? = null
    }

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun anImmediateRestartDoesNotReplayTheOldSessionBeforeItsCancel() =
        runTest {
            val lock = GatedLock()
            val model =
                LiveWorkoutViewModel(
                    store,
                    DefaultWorkoutReducer(),
                    TestClock(),
                    RecordingEffects(),
                    finisher = Finisher(store),
                    planLock = lock,
                )
            val plan = plan("p1", today.iso)
            model.startPlan(plan, today)
            model.discard()

            model.startPlan(plan, today)
            assertEquals(listOf("start 1", "cancel at-1"), lock.calls)

            lock.cancelGate.complete(Unit)

            assertEquals(listOf("start 1", "cancel at-1", "cancelled", "start 2"), lock.calls)
        }
}

/** A queued cancel of the same plan is dropped before its start; another plan's stays. */
class PlanLockQueueTest {
    @Test
    fun beforeStartDropsOnlyThisPlansQueuedCancel() =
        runTest {
            val outbox = MemoryOutbox()
            outbox.enqueue(cancelEntry("c1", "p1"))
            outbox.enqueue(cancelEntry("c2", "p2"))

            PlanLockQueue(outbox) { it() }.beforeStart("p1")

            assertEquals(listOf("c2"), outbox.pending().map { it.id.value })
        }

    private fun cancelEntry(
        id: String,
        planId: String,
    ) = OutboxEntry(
        LocalId(id),
        OutboxKind.CancelPlan,
        MakarraJson.encodeToString(CancelPlanPayload.serializer(), CancelPlanPayload(planId, "at-old")),
        Instant.parse("2026-12-08T18:00:00Z"),
        attempts = 0,
    )
}
