package dev.stammkneipe.makarra.wear

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.SetTarget
import dev.stammkneipe.makarra.model.WatchCommand
import dev.stammkneipe.makarra.model.WatchContext
import dev.stammkneipe.makarra.model.WatchSnapshot
import dev.stammkneipe.makarra.model.WatchWire
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.training.FinishOutcome
import dev.stammkneipe.makarra.training.Finisher
import dev.stammkneipe.makarra.training.MemoryDraftStore
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Training beenden" from the watch, phone side (iOS #406 semantics). */
class WatchFinishBridgeTest {
    private val t0: Instant = Instant.parse("2026-12-02T18:10:00Z")
    private var now: Instant = t0
    private val exerciseId = LocalId("e1")
    private val warmupSet = LocalId("w1")
    private val workSet = LocalId("s1")

    private class RecordingTransport : PhoneWatchLink.Transport {
        val snapshots = mutableListOf<ByteArray>()

        override suspend fun putSnapshot(bytes: ByteArray) {
            snapshots.add(bytes)
        }

        override suspend fun wake(path: String) = Unit

        fun last(): WatchSnapshot = assertIs<WatchContext.Workout>(WatchWire.decodeContext(snapshots.last())).snapshot
    }

    private class FakeFinisher(
        var outcome: FinishOutcome,
    ) : Finisher {
        var finishes = 0

        override suspend fun finish(): FinishOutcome {
            finishes += 1
            return outcome
        }

        override suspend fun discard() = Unit

        override fun takePlanNotice(): String? = null
    }

    private fun draft(
        warmupDone: Boolean = true,
        workDone: Boolean = true,
    ) = WorkoutDraft(
        clientRequestId = "app-1",
        planId = null,
        title = "Push",
        performedOn = CalendarDate("2026-12-02"),
        exercises =
            listOf(
                DraftExercise(
                    exerciseId,
                    "bench",
                    "Bank",
                    ExerciseKind.Strength,
                    ExerciseMeasure.Reps,
                    null,
                    listOf(
                        DraftSet(warmupSet, 10, 20.0, restSeconds = 0, done = warmupDone, null, warmup = true, null),
                        DraftSet(workSet, 8, 50.0, restSeconds = 90, done = workDone, null, warmup = false, null),
                        DraftSet(LocalId("s2"), 8, 50.0, restSeconds = 90, done = false, null, warmup = false, null),
                    ),
                    superset = null,
                ),
            ),
        rest = RestState.Idle,
        startedAt = t0,
        recorder = HealthRecorder.Off,
        stopwatch = null,
    )

    private fun finish(
        id: String,
        workout: String = "app-1",
    ) = WatchCommand(id, t0, WatchCommand.Action.Finish(workout))

    private class Setup(
        val store: MemoryDraftStore,
        val transport: RecordingTransport,
        val link: PhoneWatchLink,
        val finisher: FakeFinisher,
        val reporting: WatchReportingFinisher,
    ) {
        val requests = mutableListOf<Unit>()
    }

    private fun setup(
        outcome: FinishOutcome = FinishOutcome.Posted,
        withScreen: Boolean = true,
    ): Setup {
        val store = MemoryDraftStore(draft())
        val transport = RecordingTransport()
        val link = PhoneWatchLink(store, DefaultWorkoutReducer(), { now }, transport)
        val finisher = FakeFinisher(outcome)
        val built = Setup(store, transport, link, finisher, WatchReportingFinisher(finisher, link.watchFinish))
        if (withScreen) link.watchFinish.onRequested = { built.requests.add(Unit) }
        return built
    }

    @Test
    fun snapshotsCountDoneWorkSetsOnlyWithALiveScreenAndGrowTheRevision() =
        runTest {
            val withScreen = setup()
            withScreen.link.publish(draft())
            val first = withScreen.transport.last()
            assertEquals(1, first.workSetsDone)
            withScreen.link.publish(draft())
            val second = withScreen.transport.last()
            assertTrue(checkNotNull(second.revision) > checkNotNull(first.revision))

            val noScreen = setup(withScreen = false)
            noScreen.link.publish(draft())
            assertNull(noScreen.transport.last().workSetsDone)
        }

    @Test
    fun aWatchFinishStartsTheScreensFinishOnceAndStaysUnconfirmedUntilItEnds() =
        runTest {
            val s = setup()
            s.link.apply(listOf(finish("f1")))
            s.link.apply(listOf(finish("f1")))

            assertEquals(1, s.requests.size)
            val saving = s.transport.last()
            assertEquals(true, saving.finishing)
            assertFalse("f1" in saving.applied)

            s.reporting.finish()
            assertTrue("f1" in s.link.appliedIds())
        }

    @Test
    fun aFailedPostTellsTheWatchAndAllowsANewFinish() =
        runTest {
            val s = setup(outcome = FinishOutcome.NothingToPost)
            s.link.apply(listOf(finish("f1")))
            s.reporting.finish()

            val failed = s.transport.last()
            assertEquals(true, failed.finishFailed)
            assertNull(failed.finishing)
            assertTrue("f1" in failed.applied)

            s.link.apply(listOf(finish("f2")))
            assertEquals(2, s.requests.size)
            assertEquals(true, s.transport.last().finishing)
        }

    @Test
    fun aWatchTapAfterAFailedFinishClearsTheNotice() =
        runTest {
            val s = setup(outcome = FinishOutcome.NothingToPost)
            s.link.apply(listOf(finish("f1")))
            s.reporting.finish()
            assertEquals(true, s.transport.last().finishFailed)

            s.link.apply(
                listOf(WatchCommand("e1", t0, WatchCommand.Action.Edit(SetTarget(exerciseId, LocalId("s2")), 9, 52.0))),
            )
            assertNull(s.transport.last().finishFailed)
        }

    @Test
    fun aFinishForAnotherWorkoutIsConfirmedAndIgnored() =
        runTest {
            val s = setup()
            s.link.apply(listOf(finish("f1", workout = "app-0")))
            assertEquals(0, s.requests.size)
            assertTrue("f1" in s.transport.last().applied)
        }

    @Test
    fun withoutALiveScreenAFinishWaitsUnconfirmed() =
        runTest {
            val s = setup(withScreen = false)
            s.link.apply(listOf(finish("f1")))
            assertFalse("f1" in s.link.appliedIds())
        }

    @Test
    fun aFinishTheScreenNeverReportedStopsBlockingAfterAMinute() =
        runTest {
            val s = setup()
            s.link.apply(listOf(finish("f1")))
            s.link.apply(listOf(finish("f2")))
            assertEquals(1, s.requests.size)
            now = t0.plusSeconds(WatchFinishBridge.STALE_SECONDS)
            s.link.apply(listOf(finish("f2")))
            assertEquals(2, s.requests.size)
        }

    @Test
    fun aPhoneTapFinishReportsNothingToTheWatch() =
        runTest {
            val s = setup()
            s.link.publish(draft())
            val before = s.transport.snapshots.size
            s.reporting.finish()
            assertEquals(before, s.transport.snapshots.size)
            assertEquals(1, s.finisher.finishes)
        }
}
