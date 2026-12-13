package dev.stammkneipe.makarra.health

import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.WeightRecord
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.HealthSink
import dev.stammkneipe.makarra.model.HeartSample
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.NewStrengthSession
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.WorkoutCommand
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.training.FinishHealth
import dev.stammkneipe.makarra.training.FinishOutcome
import dev.stammkneipe.makarra.training.FinishWorkout
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.TestClock
import dev.stammkneipe.makarra.training.exercise
import dev.stammkneipe.makarra.ui.tracking.BikeViewModel
import dev.stammkneipe.makarra.ui.tracking.FormStatus
import dev.stammkneipe.makarra.ui.tracking.Harness
import dev.stammkneipe.makarra.ui.tracking.SwimViewModel
import dev.stammkneipe.makarra.ui.tracking.TrackingDeps
import dev.stammkneipe.makarra.ui.tracking.WeightOutcome
import dev.stammkneipe.makarra.ui.tracking.WeightViewModel
import dev.stammkneipe.makarra.ui.tracking.conflict
import dev.stammkneipe.makarra.ui.tracking.offline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.lang.reflect.Proxy
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** A [HealthSink] that records every write as one line. [fail] makes each write throw. */
class RecordingSink(
    private val fail: Boolean = false,
) : HealthSink {
    val writes = mutableListOf<String>()

    private fun record(line: String) {
        writes += line
        if (fail) throw IOException("health down")
    }

    override suspend fun writeStrength(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        title: String,
        heartRate: List<HeartSample>,
    ) = record("strength $clientRequestId $start $end $title")

    override suspend fun writeBike(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        distanceKm: Double?,
        kcal: Int?,
    ) = record("bike $clientRequestId $start $end $distanceKm $kcal")

    override suspend fun writeSwim(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        distanceM: Int?,
        poolLengthM: Int?,
        kcal: Int?,
    ) = record("swim $clientRequestId $start $end $distanceM $poolLengthM $kcal")

    override suspend fun writeWeight(
        clientRequestId: String,
        measuredOn: CalendarDate,
        weightKg: Double,
    ) = record("weight $clientRequestId ${measuredOn.iso} $weightKg")
}

/** Only `createStrength`; it answers [reply] or throws. */
private class StrengthApi(
    var reply: (NewStrengthSession) -> Idempotent<StrengthSession>,
) : MakarraApi by unexpected {
    override suspend fun createStrength(body: NewStrengthSession) = reply(body)
}

private val unexpected: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { _, method, _ ->
        throw AssertionError("unexpected API call ${method.name}")
    } as MakarraApi

private const val STAMP = "2026-12-08T18:00:00Z"

private fun stored(body: NewStrengthSession) =
    Idempotent(
        StrengthSession("s1", body.clientRequestId, body.performedOn, null, emptyList(), STAMP, STAMP),
        replayed = false,
    )

/** #166: Health Connect is written only after the server stored the save, and never fails it. */
class HealthWriteTest {
    private val clock = TestClock()
    private val reducer = DefaultWorkoutReducer()
    private val store = MemoryDraftStore()
    private val sink = RecordingSink()
    private val started = Instant.parse("2026-12-08T17:00:00Z")

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun draft(
        recorder: HealthRecorder,
        startedAt: Instant? = started,
    ): WorkoutDraft {
        val free = reducer.free(CalendarDate("2026-12-08"), "app-fixed", "Push", started)
        val added = reducer.addExercise(free, exercise("bench"))
        val ex = added.exercises[0]
        return reducer
            .reduce(added, WorkoutCommand.ToggleSet(ex.id, ex.sets[0].id), started)
            .draft
            .copy(recorder = recorder, startedAt = startedAt)
    }

    private fun finish(
        api: MakarraApi = StrengthApi(::stored),
        health: HealthSink = sink,
    ) = FinishWorkout(store, reducer, api, MemoryOutbox(), clock, FinishHealth(health))

    @Test
    fun aPostedPhoneWorkoutWritesOneSessionFromStartToFinish() =
        runTest {
            store.draft = draft(HealthRecorder.Phone)

            assertEquals(FinishOutcome.Posted, finish().finish())

            assertEquals(listOf("strength app-fixed $started ${clock.now} Push"), sink.writes)
        }

    @Test
    fun recorderOffDoesNotCallTheSink() =
        runTest {
            store.draft = draft(HealthRecorder.Off)

            assertEquals(FinishOutcome.Posted, finish().finish())

            assertEquals(emptyList(), sink.writes)
        }

    @Test
    fun noStartDoesNotCallTheSink() =
        runTest {
            store.draft = draft(HealthRecorder.Phone, startedAt = null)

            assertEquals(FinishOutcome.Posted, finish().finish())

            assertEquals(emptyList(), sink.writes)
        }

    @Test
    fun aFailedPostWritesNothing() =
        runTest {
            store.draft = draft(HealthRecorder.Phone)

            assertIs<FinishOutcome.Failed>(finish(StrengthApi { throw offline() }).finish())

            assertEquals(emptyList(), sink.writes)
        }

    @Test
    fun bikeAndSwimWriteAfterTheirPostWithTheSheetsRequestId() =
        runTest {
            val h = Harness()
            val today = CalendarDate("2026-12-08")
            val api = HealthWritingApi(h.api, sink, clock)
            val bike = BikeViewModel(api, today, requestId = "app-b")
            bike.edit { it.copy(minutes = "60", km = "20") }
            bike.submit()
            val swim = SwimViewModel(api, today, requestId = "app-s")
            swim.edit { it.copy(minutes = "30", meters = "1000") }
            swim.submit()

            assertEquals(FormStatus.Saved, bike.state.value.status)
            assertEquals(FormStatus.Saved, swim.state.value.status)
            val end = clock.now
            assertEquals(
                listOf(
                    "bike app-b ${end.minusSeconds(3600)} $end 20.0 null",
                    "swim app-s ${end.minusSeconds(1800)} $end 1000 25 null",
                ),
                sink.writes,
            )
        }

    @Test
    fun aFailedBikePostWritesNothing() =
        runTest {
            val h = Harness()
            h.api.bikeReply = { throw offline() }
            val bike = BikeViewModel(HealthWritingApi(h.api, sink, clock), CalendarDate("2026-12-08"))
            bike.edit { it.copy(minutes = "60") }
            bike.submit()

            assertIs<FormStatus.Failed>(bike.state.value.status)
            assertEquals(emptyList(), sink.writes)
        }

    @Test
    fun aWeighInWritesAfterThePostAndAfterThe409Patch() =
        runTest {
            val h = Harness()
            val deps = TrackingDeps(HealthWritingApi(h.api, sink, clock), h.mirror, h.outbox, {}, h.clock) {}
            val model = WeightViewModel(deps)
            val body = NewBodyweight(CalendarDate("2026-12-08"), 82.4, null)

            assertEquals(WeightOutcome.Saved, model.save(body))
            h.api.createReply = { throw conflict("measured_on_taken", "w-old") }
            assertEquals(WeightOutcome.Saved, model.save(body.copy(weightKg = 82.0)))

            assertEquals(listOf("weight w-new 2026-12-08 82.4", "weight w-old 2026-12-08 82.0"), sink.writes)
        }

    @Test
    fun aQueuedWeighInIsNotWritten() =
        runTest {
            val h = Harness()
            h.api.createReply = { throw offline() }
            val deps = TrackingDeps(HealthWritingApi(h.api, sink, clock), h.mirror, h.outbox, {}, h.clock) {}
            val model = WeightViewModel(deps)

            assertEquals(WeightOutcome.Queued, model.save(NewBodyweight(CalendarDate("2026-12-08"), 82.4, null)))

            assertEquals(emptyList(), sink.writes)
        }

    @Test
    fun theRealSinkSwallowsHealthFailuresSoTheFinishStaysPosted() =
        runTest {
            store.draft = draft(HealthRecorder.Phone)
            val all = HealthAccess.Granted(HealthPermissions.writable, HealthPermissions.readable)
            val failing = HealthConnectSink({ all }, { throw SecurityException("revoked") }, clock)

            assertEquals(FinishOutcome.Posted, finish(health = failing).finish())
        }

    @Test
    fun aNewWorkoutRecordsOnThePhoneOnlyWithExerciseWriteAccess() {
        val session = HealthAccess.Granted(setOf(ExerciseSessionRecord::class), emptySet())
        val weightOnly = HealthAccess.Granted(setOf(WeightRecord::class), emptySet())

        assertEquals(HealthRecorder.Phone, session.recorder)
        assertEquals(HealthRecorder.Off, weightOnly.recorder)
        assertEquals(HealthRecorder.Off, HealthAccess.NotGranted.recorder)
        assertEquals(HealthRecorder.Off, HealthAccess.Unavailable.recorder)
    }
}
