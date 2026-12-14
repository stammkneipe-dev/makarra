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
import dev.stammkneipe.makarra.model.WatchAck
import dev.stammkneipe.makarra.model.WatchWire
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.training.MemoryDraftStore
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/**
 * Regression: [PlayWearTransport] wraps Data Layer failures in [WatchTransportException], so
 * the listener services must catch that type too. Before the fix a failing snapshot publish
 * escaped delivery and crashed the process on the listener thread. Tests go through each
 * service's `deliver`, the seam `onDataChanged` delegates to after extracting payloads.
 */
@RunWith(RobolectricTestRunner::class)
class WatchListenerFailureTest {
    private val t0: Instant = Instant.parse("2026-12-02T18:10:00Z")

    private object FailingTransport : PhoneWatchLink.Transport {
        override suspend fun putSnapshot(bytes: ByteArray): Unit = throw WatchTransportException(IllegalStateException("no peer"))

        override suspend fun wake(path: String) = Unit
    }

    @After
    fun clearLink() {
        WatchLinkStore.current = null
    }

    @Test
    fun outboxListenerSurvivesATransportFailure() {
        WatchLinkStore.current =
            PhoneWatchLink(MemoryDraftStore(), DefaultWorkoutReducer(), { t0 }, FailingTransport)
        val service = Robolectric.buildService(WatchOutboxListenerService::class.java).create().get()

        service.deliver(listOf(WatchWire.encodeCommands(emptyList())))
    }

    @Test
    fun ackListenerSurvivesATransportFailure() {
        val draft =
            WorkoutDraft(
                clientRequestId = "app-1",
                planId = null,
                title = "Push",
                performedOn = CalendarDate("2026-12-02"),
                exercises =
                    listOf(
                        DraftExercise(
                            LocalId("e1"),
                            "bench",
                            "Bank",
                            ExerciseKind.Strength,
                            ExerciseMeasure.Reps,
                            null,
                            listOf(
                                DraftSet(
                                    LocalId("s1"),
                                    8,
                                    50.0,
                                    restSeconds = 90,
                                    done = false,
                                    null,
                                    warmup = false,
                                    null,
                                ),
                            ),
                            superset = null,
                        ),
                    ),
                rest = RestState.Idle,
                startedAt = t0,
                recorder = HealthRecorder.Phone,
                stopwatch = null,
            )
        WatchLinkStore.current =
            PhoneWatchLink(MemoryDraftStore(draft), DefaultWorkoutReducer(), { t0 }, FailingTransport)
        val service = Robolectric.buildService(WatchAckListenerService::class.java).create().get()

        service.deliver(listOf(WatchWire.encodeAck(WatchAck("app-1", true, t0))))
    }
}
