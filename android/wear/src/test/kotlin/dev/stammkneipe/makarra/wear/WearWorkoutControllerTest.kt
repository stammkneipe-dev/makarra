package dev.stammkneipe.makarra.wear

import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.HeartSample
import dev.stammkneipe.makarra.model.HeartSeries
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.SetTarget
import dev.stammkneipe.makarra.model.WatchAck
import dev.stammkneipe.makarra.model.WatchContext
import dev.stammkneipe.makarra.model.WatchEnding
import dev.stammkneipe.makarra.model.WatchNextSet
import dev.stammkneipe.makarra.model.WatchSnapshot
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.test.assertIs

/** The watch binding and heart flow (issue #169) against faked ports: what the service drives. */
class WearWorkoutControllerTest {
    private val t0: Instant = Instant.parse("2026-12-02T18:10:00Z")
    private var now: Instant = t0

    private class FakeRecorder(
        var startResult: Boolean = true,
    ) : ExerciseRecorderPort {
        var starts = 0
        var ends = 0
        private val hr = MutableStateFlow<Int?>(null)
        override val heartRate: StateFlow<Int?> = hr
        private val abnormal = MutableSharedFlow<RecorderAbnormalEnd>(extraBufferCapacity = 1)
        override val abnormalEnd: SharedFlow<RecorderAbnormalEnd> = abnormal

        override suspend fun start(): Boolean {
            starts += 1
            return startResult
        }

        override suspend fun end() {
            ends += 1
        }
    }

    private class FakeSide : WatchSidePort {
        val acks = mutableListOf<WatchAck>()
        val hearts = mutableListOf<HeartSample>()
        val series = mutableListOf<HeartSeries>()

        override suspend fun ack(ack: WatchAck) {
            acks += ack
        }

        override suspend fun heart(sample: HeartSample) {
            hearts += sample
        }

        override suspend fun heartSeries(series: HeartSeries) {
            this.series += series
        }
    }

    private class FakeVibrator : RestVibrator {
        var count = 0

        override fun vibrate() {
            count += 1
        }
    }

    private class FakeNotifier : ExerciseEndedNotifier {
        val reasons = mutableListOf<RecorderAbnormalEnd>()

        override fun exerciseEnded(reason: RecorderAbnormalEnd) {
            reasons += reason
        }
    }

    private val recorder = FakeRecorder()
    private val side = FakeSide()
    private val vibrator = FakeVibrator()
    private val notifier = FakeNotifier()
    private val controller = WearWorkoutController(recorder, side, vibrator, notifier, clock = { now })

    private fun snapshot(
        id: String = "app-1",
        recorder: HealthRecorder = HealthRecorder.Watch,
        restEndsAt: Instant? = null,
    ) = WatchSnapshot(
        title = "Push",
        next =
            WatchNextSet(
                SetTarget(LocalId("e1"), LocalId("s1")),
                "Bank",
                "Satz 1",
                8,
                50.0,
                warmup = false,
                cardio = false,
                timed = false,
                targetSeconds = null,
            ),
        restEndsAt = restEndsAt,
        setsDone = 0,
        setsTotal = 1,
        clientRequestId = id,
        recorder = recorder,
        steps = emptyList(),
        applied = emptyList(),
        stopwatch = null,
        heartRateBpm = null,
        ended = null,
    )

    private fun workout(
        id: String = "app-1",
        recorder: HealthRecorder = HealthRecorder.Watch,
        restEndsAt: Instant? = null,
    ) = WatchContext.Workout(snapshot(id, recorder, restEndsAt))

    private fun recording(): WearUiState.Recording = assertIs<WearUiState.Recording>(controller.uiState.value)

    @Test
    fun watchSnapshotStartsTheExerciseAndAcksTrue() =
        runTest {
            controller.onContext(workout())

            assertEquals(1, recorder.starts)
            assertEquals(listOf(WatchAck("app-1", true, t0)), side.acks)
            assertTrue(recording().recording)
        }

    @Test
    fun aRefusedStartAcksFalseAndBindsNothing() =
        runTest {
            recorder.startResult = false
            controller.onContext(workout())
            controller.onHeartRate(100)

            assertEquals(listOf(WatchAck("app-1", false, t0)), side.acks)
            assertEquals(emptyList<HeartSample>(), side.hearts)
            assertEquals(false, recording().recording)
        }

    @Test
    fun aPhoneSnapshotEndsTheBoundExercise() =
        runTest {
            controller.onContext(workout())
            controller.onContext(workout(recorder = HealthRecorder.Phone))

            assertEquals(1, recorder.ends)
            assertEquals(false, recording().recording)
        }

    @Test
    fun aNewWorkoutReplacesTheBoundExercise() =
        runTest {
            controller.onContext(workout())
            controller.onContext(workout(id = "app-2"))

            assertEquals(1, recorder.ends)
            assertEquals(2, recorder.starts)
            assertEquals("app-2", recording().snapshot.clientRequestId)
            assertTrue(recording().recording)
        }

    @Test
    fun idleEndsTheExercise() =
        runTest {
            controller.onContext(workout())
            controller.onContext(WatchContext.Idle)

            assertEquals(1, recorder.ends)
            assertEquals(WearUiState.Idle, controller.uiState.value)
        }

    @Test
    fun heartPublishesThrottledAndTheSeriesStaysBounded() =
        runTest {
            controller.onContext(workout())
            controller.onHeartRate(100)
            now = t0.plusSeconds(1)
            controller.onHeartRate(101)
            now = t0.plusSeconds(5)
            controller.onHeartRate(102)

            assertEquals(listOf(HeartSample(t0, 100), HeartSample(t0.plusSeconds(5), 102)), side.hearts)
            assertEquals(side.hearts, controller.series())
            assertEquals(102, recording().heartRateBpm)
        }

    @Test
    fun restEndVibratesOnceWhileRecording() =
        runTest {
            controller.onContext(workout(restEndsAt = t0.plusSeconds(90)))
            // The phone's next publish confirms the binding well inside the stale window.
            now = t0.plusSeconds(30)
            controller.onContext(workout(restEndsAt = t0.plusSeconds(90)))
            now = t0.plusSeconds(89)
            controller.tick()
            now = t0.plusSeconds(90)
            controller.tick()
            controller.tick()

            assertEquals(1, vibrator.count)
        }

    @Test
    fun aBoundExerciseSurvivesAQuietStretch() =
        runTest {
            // A follow-up snapshot confirms the binding; after that a long quiet rest (no
            // publishes for an hour) never ends it (issue #169 step 2 is the initial window).
            controller.onContext(workout())
            now = t0.plusSeconds(30)
            controller.onContext(workout())
            now = t0.plusSeconds(3600)
            controller.tick()

            assertEquals(0, recorder.ends)
            assertTrue(recording().recording)
        }

    /**
     * ADR-021 (review #261): no fresh snapshot within 60s of the exercise start ends the watch's
     * own exercise. The triggering snapshot does not count as the confirmation.
     */
    @Test
    fun noFollowUpSnapshotWithin60sEndsTheExercise() =
        runTest {
            controller.onContext(workout())
            now = t0.plusSeconds(61)
            controller.tick()

            assertEquals(1, recorder.ends)
            assertEquals(WearUiState.StaleEnded, controller.uiState.value)
            // Own exercise only: no abnormal-end notice, and nothing reaches the phone draft.
            assertEquals(emptyList<RecorderAbnormalEnd>(), notifier.reasons)
        }

    /** A fresh snapshot inside the window confirms the binding; a later quiet rest never ends it. */
    @Test
    fun followUpSnapshotWithin60sKeepsTheExerciseAlive() =
        runTest {
            controller.onContext(workout())
            now = t0.plusSeconds(30)
            controller.onContext(workout())
            now = t0.plusSeconds(61)
            controller.tick()
            assertEquals(0, recorder.ends)
            now = t0.plusSeconds(3600)
            controller.tick()

            assertEquals(0, recorder.ends)
            assertEquals(1, recorder.starts)
            assertTrue(recording().recording)
        }

    @Test
    fun aSavedEndingSendsTheSeriesAndEnds() =
        runTest {
            controller.onContext(workout())
            controller.onHeartRate(100)
            now = t0.plusSeconds(30)
            controller.onHeartRate(110)
            controller.onContext(WatchContext.Ended(WatchEnding.Saved(now)))

            assertEquals(1, recorder.ends)
            assertEquals(
                listOf(HeartSeries("app-1", listOf(HeartSample(t0, 100), HeartSample(t0.plusSeconds(30), 110)))),
                side.series,
            )
            assertEquals(WearUiState.EndedSaved, controller.uiState.value)
        }

    @Test
    fun aDiscardedEndingDropsTheSeriesAndEnds() =
        runTest {
            controller.onContext(workout())
            controller.onHeartRate(100)
            controller.onContext(WatchContext.Ended(WatchEnding.Discarded(now)))

            assertEquals(1, recorder.ends)
            assertEquals(emptyList<HeartSeries>(), side.series)
            assertEquals(emptyList<HeartSample>(), controller.series())
            assertEquals(WearUiState.EndedDiscarded, controller.uiState.value)
        }

    @Test
    fun permissionLossClearsOnlyTheWatchBindingAndNotifies() =
        runTest {
            controller.onContext(workout())
            controller.onAbnormalEnd(RecorderAbnormalEnd.PermissionLost)
            controller.onHeartRate(100)

            // The platform already ended it: no second end, no heart side item, one notification.
            assertEquals(0, recorder.ends)
            assertEquals(emptyList<HeartSample>(), side.hearts)
            assertEquals(listOf(RecorderAbnormalEnd.PermissionLost), notifier.reasons)
            assertEquals(WearUiState.EndedAbnormally(RecorderAbnormalEnd.PermissionLost), controller.uiState.value)
        }

    @Test
    fun repeatedSnapshotsKeepTheBindingWithoutRestarting() =
        runTest {
            controller.onContext(workout())
            now = t0.plusSeconds(300)
            controller.onContext(workout())
            now = t0.plusSeconds(330)
            controller.tick()

            assertEquals(0, recorder.ends)
            assertEquals(1, recorder.starts)
            assertEquals(1, side.acks.size)
        }

    @Test
    fun thePhonesFinishingIsTimedFromItsFirstSnapshot() =
        runTest {
            controller.onContext(workout(recorder = HealthRecorder.Phone))
            val finishing = WatchContext.Workout(snapshot(recorder = HealthRecorder.Phone).copy(finishing = true))
            now = t0.plusSeconds(3)
            controller.onContext(finishing)
            now = t0.plusSeconds(10)
            controller.onContext(finishing)
            assertEquals(t0.plusSeconds(3), recording().finishingSince)

            controller.onContext(workout(recorder = HealthRecorder.Phone))
            assertEquals(null, recording().finishingSince)
        }
}
