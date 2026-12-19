package dev.stammkneipe.makarra.wear

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWatchFlow
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.HeartSample
import dev.stammkneipe.makarra.model.HeartSeries
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.SetTarget
import dev.stammkneipe.makarra.model.WatchAck
import dev.stammkneipe.makarra.model.WatchCommand
import dev.stammkneipe.makarra.model.WatchContext
import dev.stammkneipe.makarra.model.WatchPaths
import dev.stammkneipe.makarra.model.WatchWeek
import dev.stammkneipe.makarra.model.WatchWeekWire
import dev.stammkneipe.makarra.model.WatchWire
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.training.MemoryDraftStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The phone end of the data layer (issue #168): publish, replay once in order, confirm. */
class PhoneWatchLinkTest {
    private val t0: Instant = Instant.parse("2026-12-02T18:10:00Z")
    private val exerciseId = LocalId("e1")
    private val firstSet = LocalId("s1")
    private val secondSet = LocalId("s2")

    private class RecordingTransport : PhoneWatchLink.Transport {
        val snapshots = mutableListOf<ByteArray>()
        val wakes = mutableListOf<String>()
        var heartSeriesBytes: ByteArray? = null

        var failSnapshot = false

        override suspend fun putSnapshot(bytes: ByteArray) {
            if (failSnapshot) throw WatchTransportException(IllegalStateException("Wearable.API is not available"))
            snapshots.add(bytes)
        }

        override suspend fun wake(path: String) {
            wakes.add(path)
        }

        override suspend fun fetchHeartSeries(): ByteArray? = heartSeriesBytes

        val weeks = mutableListOf<ByteArray>()
        var failWeek = false

        override suspend fun putWeek(bytes: ByteArray) {
            if (failWeek) error("no peer")
            weeks.add(bytes)
        }

        fun lastContext(): WatchContext = WatchWire.decodeContext(snapshots.last())
    }

    private fun draft(
        rest: RestState = RestState.Idle,
        recorder: HealthRecorder = HealthRecorder.Off,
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
                        DraftSet(firstSet, 8, 50.0, restSeconds = 90, done = false, null, warmup = false, null),
                        DraftSet(secondSet, 6, 55.0, restSeconds = 45, done = false, null, warmup = false, null),
                    ),
                    superset = null,
                ),
            ),
        rest = rest,
        startedAt = t0,
        recorder = recorder,
        stopwatch = null,
    )

    private fun link(
        store: MemoryDraftStore,
        transport: RecordingTransport,
        ackScope: CoroutineScope? = null,
    ): PhoneWatchLink =
        if (ackScope == null) {
            PhoneWatchLink(store, DefaultWorkoutReducer(), { t0 }, transport)
        } else {
            PhoneWatchLink(
                store,
                DefaultWorkoutReducer(),
                { t0 },
                transport,
                runtime = WatchLinkRuntime(ackScope = ackScope),
            )
        }

    private fun complete(
        id: String,
        set: LocalId,
        at: Instant,
        reps: Int = 8,
        weightKg: Double? = 50.0,
    ) = WatchCommand(id, at, WatchCommand.Action.Complete(SetTarget(exerciseId, set), reps, weightKg))

    @Test
    fun publishOfNullDraftWritesIdleAndWakes() =
        runTest {
            val transport = RecordingTransport()
            link(MemoryDraftStore(), transport).publish(null)

            assertEquals(WatchContext.Idle, transport.lastContext())
            assertEquals(listOf(WatchPaths.SNAPSHOT), transport.wakes)
        }

    @Test
    fun publishOfADraftRoundTripsToTheSameSnapshot() =
        runTest {
            val transport = RecordingTransport()
            val draft = draft()
            link(MemoryDraftStore(draft), transport).publish(draft)

            val context = assertIs<WatchContext.Workout>(transport.lastContext())
            // The link stamps every snapshot with a growing revision (#406); the rest is the flow's.
            assertNotNull(context.snapshot.revision)
            assertEquals(DefaultWatchFlow.snapshot(draft, emptyList(), null), context.snapshot.copy(revision = null))
        }

    @Test
    fun aCommandAppliedTwiceChangesTheDraftOnce() =
        runTest {
            val store = MemoryDraftStore(draft())
            val transport = RecordingTransport()
            val phone = link(store, transport)
            val command = complete("c1", firstSet, t0)

            phone.apply(listOf(command))
            phone.apply(listOf(command))
            phone.apply(listOf(command, command))

            assertEquals(1, store.saves)
            val saved = checkNotNull(store.draft)
            assertTrue(saved.exercises[0].sets[0].done)
            // The rest runs from the tap, not from the later replay.
            assertEquals(RestState.Running(t0.plusSeconds(90), 90), saved.rest)
            val context = assertIs<WatchContext.Workout>(transport.lastContext())
            assertEquals(listOf("c1"), context.snapshot.applied)
            assertEquals(1, context.snapshot.setsDone)
        }

    @Test
    fun commandsApplyInListOrderAtTheirTapTime() =
        runTest {
            val store = MemoryDraftStore(draft())
            val phone = link(store, RecordingTransport())
            val later = t0.plusSeconds(300)

            phone.apply(
                listOf(
                    complete("c1", firstSet, t0),
                    complete("c2", secondSet, later, reps = 6, weightKg = 55.0),
                ),
            )

            val saved = checkNotNull(store.draft)
            assertEquals(2, saved.exercises[0].sets.count { it.done })
            assertEquals(RestState.Running(later.plusSeconds(45), 45), saved.rest)
            assertEquals(listOf("c1", "c2"), phone.appliedIds())
        }

    @Test
    fun editChangesValuesWithoutCompletingAndSkipRestClearsTheRest() =
        runTest {
            val rest = RestState.Running(t0.plusSeconds(90), 90)
            val store = MemoryDraftStore(draft(rest))
            val phone = link(store, RecordingTransport())

            phone.apply(
                listOf(
                    WatchCommand(
                        "c1",
                        t0,
                        WatchCommand.Action.Edit(SetTarget(exerciseId, firstSet), 10, 60.0),
                    ),
                ),
            )
            var saved = checkNotNull(store.draft)
            assertEquals(10, saved.exercises[0].sets[0].reps)
            assertEquals(60.0, saved.exercises[0].sets[0].weightKg)
            assertTrue(!saved.exercises[0].sets[0].done)

            phone.apply(listOf(WatchCommand("c2", t0, WatchCommand.Action.SkipRest)))
            saved = checkNotNull(store.draft)
            assertEquals(RestState.Idle, saved.rest)
            assertEquals(2, store.saves)
        }

    @Test
    fun commandsWithoutADraftAreIgnoredButRemembered() =
        runTest {
            val store = MemoryDraftStore()
            val transport = RecordingTransport()
            val phone = link(store, transport)
            val command = complete("c1", firstSet, t0)

            phone.apply(listOf(command))
            phone.apply(listOf(command))

            assertEquals(0, store.saves)
            assertNull(store.draft)
            assertEquals(listOf("c1"), phone.appliedIds())
            assertEquals(WatchContext.Idle, transport.lastContext())
        }

    @Test
    fun moreThan128AppliedIdsDropTheOldest() =
        runTest {
            val store = MemoryDraftStore()
            val phone = link(store, RecordingTransport())
            val commands = (0 until 130).map { WatchCommand("c$it", t0, WatchCommand.Action.SkipRest) }

            phone.apply(commands)

            val applied = phone.appliedIds()
            assertEquals(WatchCommandLedger.MAX_APPLIED, applied.size)
            assertEquals("c2", applied.first())
            assertEquals("c129", applied.last())

            // The forgotten oldest may arrive again; the rest stays remembered.
            phone.apply(listOf(WatchCommand("c0", t0, WatchCommand.Action.SkipRest)))
            assertEquals("c3", phone.appliedIds().first())
            assertEquals("c0", phone.appliedIds().last())
        }

    @Test
    fun receivedOutboxBytesReachApplyAndConfirm() =
        runTest {
            val store = MemoryDraftStore(draft())
            val transport = RecordingTransport()
            val phone = link(store, transport)
            val bytes = WatchWire.encodeCommands(listOf(complete("c1", firstSet, t0)))

            assertTrue(phone.applyBytes(bytes))
            // The same received item again (Data Layer redelivery) still applies once.
            assertTrue(phone.applyBytes(bytes))

            assertEquals(1, store.saves)
            assertTrue(checkNotNull(store.draft).exercises[0].sets[0].done)
            val context = assertIs<WatchContext.Workout>(transport.lastContext())
            assertEquals(listOf("c1"), context.snapshot.applied)
        }

    @Test
    fun malformedReceivedBytesApplyNothing() =
        runTest {
            val store = MemoryDraftStore(draft())
            val transport = RecordingTransport()
            val phone = link(store, transport)

            assertTrue(!phone.applyBytes(byteArrayOf(0, 1, 2)))
            assertTrue(!phone.applyBytes("not json".encodeToByteArray()))

            assertEquals(0, store.saves)
            assertTrue(transport.snapshots.isEmpty())
            assertTrue(phone.appliedIds().isEmpty())
        }

    /** #170: a stats refresh publishes the current week (the last one) and wakes the watch. */
    @Test
    fun publishWeekWritesTheCurrentWeekAndWakes() =
        runTest {
            val transport = RecordingTransport()
            val phone = link(MemoryDraftStore(), transport)
            val response =
                WeeksResponse(
                    target = 3,
                    weeks =
                        listOf(
                            WeekStat(CalendarDate("2026-12-07"), CalendarDate("2026-12-13"), 1, 0, metTarget = false),
                            WeekStat(CalendarDate("2026-12-14"), CalendarDate("2026-12-20"), 2, 0, metTarget = false),
                        ),
                )

            phone.weekPublisher.publish(response)

            assertEquals(
                listOf(WatchWeek(2, 3, CalendarDate("2026-12-14"))),
                transport.weeks.map(WatchWeekWire::decode),
            )
            assertEquals(listOf(WatchPaths.WEEK), transport.wakes)
        }

    /** #170 edge cases: no week publishes nothing, and a dead Data Layer never fails the refresh. */
    @Test
    fun publishWeekWithoutAWeekOrAPeerPublishesNothing() =
        runTest {
            val transport = RecordingTransport()
            val phone = link(MemoryDraftStore(), transport)

            phone.weekPublisher.publish(WeeksResponse(target = 3, weeks = emptyList()))
            assertTrue(transport.weeks.isEmpty())

            transport.failWeek = true
            phone.weekPublisher.publish(
                WeeksResponse(
                    target = 3,
                    weeks =
                        listOf(
                            WeekStat(CalendarDate("2026-12-14"), CalendarDate("2026-12-20"), 2, 0, metTarget = false),
                        ),
                ),
            )
            assertTrue(transport.weeks.isEmpty())
        }

    @Test
    fun publishOfAPhoneDraftAsksTheWatchWithoutSelectingIt() =
        runTest {
            val store = MemoryDraftStore(draft(recorder = HealthRecorder.Phone))
            val transport = RecordingTransport()
            link(store, transport).publish(store.draft)

            val context = assertIs<WatchContext.Workout>(transport.lastContext())
            assertEquals(HealthRecorder.Watch, context.snapshot.recorder)
            // The ask alone never selects the watch: the stored draft stays Phone until the ack.
            assertEquals(HealthRecorder.Phone, store.draft?.recorder)
        }

    @Test
    fun aStartedAckWithinTheWindowSelectsTheWatchAndReportsTheDraft() =
        runTest {
            val store = MemoryDraftStore(draft(recorder = HealthRecorder.Phone))
            val transport = RecordingTransport()
            val phone = link(store, transport)
            val reported = mutableListOf<WorkoutDraft?>()
            phone.onDraftApplied = { reported.add(it) }
            phone.publish(store.draft)

            assertTrue(phone.onAckBytes(WatchWire.encodeAck(WatchAck("app-1", started = true, t0))))

            assertEquals(HealthRecorder.Watch, store.draft?.recorder)
            val context = assertIs<WatchContext.Workout>(transport.lastContext())
            assertEquals(HealthRecorder.Watch, context.snapshot.recorder)
            assertEquals(HealthRecorder.Watch, reported.single()?.recorder)
        }

    @Test
    fun aRefusedAckFallsBackToPhoneImmediately() =
        runTest {
            val store = MemoryDraftStore(draft(recorder = HealthRecorder.Phone))
            val transport = RecordingTransport()
            val phone = link(store, transport)
            phone.publish(store.draft)

            phone.onAck(WatchAck("app-1", started = false, t0))

            assertEquals(HealthRecorder.Phone, store.draft?.recorder)
            val context = assertIs<WatchContext.Workout>(transport.lastContext())
            assertEquals(HealthRecorder.Phone, context.snapshot.recorder)
        }

    @Test
    fun anAckForAnotherWorkoutIsIgnored() =
        runTest {
            val store = MemoryDraftStore(draft(recorder = HealthRecorder.Phone))
            val transport = RecordingTransport()
            val phone = link(store, transport)
            phone.publish(store.draft)
            val snapshots = transport.snapshots.size

            assertTrue(phone.onAckBytes(WatchWire.encodeAck(WatchAck("app-2", started = true, t0))))

            assertEquals(HealthRecorder.Phone, store.draft?.recorder)
            assertEquals(snapshots, transport.snapshots.size)
            assertTrue(!phone.onAckBytes(byteArrayOf(1, 2, 3)))
        }

    @OptIn(ExperimentalCoroutinesApi::class) // TestScope and advanceTimeBy are still marked experimental.
    @Test
    fun noAckWithinEightSecondsFallsBackToPhoneAndRepublishes() =
        runTest {
            val store = MemoryDraftStore(draft(recorder = HealthRecorder.Phone))
            val transport = RecordingTransport()
            val phone = link(store, transport, TestScope(testScheduler))
            phone.publish(store.draft)

            advanceTimeBy(7_999)
            runCurrent()
            var context = assertIs<WatchContext.Workout>(transport.lastContext())
            assertEquals(HealthRecorder.Watch, context.snapshot.recorder)

            advanceTimeBy(1)
            runCurrent()
            context = assertIs<WatchContext.Workout>(transport.lastContext())
            assertEquals(HealthRecorder.Phone, context.snapshot.recorder)
            assertEquals(HealthRecorder.Phone, store.draft?.recorder)
        }

    @OptIn(ExperimentalCoroutinesApi::class) // TestScope and advanceTimeBy are still marked experimental.
    @Test
    fun ackTimeoutWithoutWearableApiSettlesAsPhoneWithoutCrashing() =
        runTest {
            val store = MemoryDraftStore(draft(recorder = HealthRecorder.Phone))
            val transport = RecordingTransport()
            val uncaught = mutableListOf<Throwable>()
            val ackScope =
                CoroutineScope(
                    StandardTestDispatcher(testScheduler) +
                        SupervisorJob() +
                        CoroutineExceptionHandler { _, failure -> uncaught.add(failure) },
                )
            val phone = link(store, transport, ackScope)
            phone.publish(store.draft)
            transport.failSnapshot = true

            advanceTimeBy(8_000)
            runCurrent()

            assertEquals(emptyList(), uncaught)
            assertEquals(HealthRecorder.Phone, store.draft?.recorder)
        }

    @Test
    fun aLateAckAfterTheTimeoutDoesNotSelectTheWatch() =
        runTest {
            val store = MemoryDraftStore(draft(recorder = HealthRecorder.Phone))
            val transport = RecordingTransport()
            val phone = link(store, transport)
            phone.publish(store.draft)
            phone.expireAck("app-1")

            phone.onAck(WatchAck("app-1", started = true, t0.plusSeconds(9)))

            assertEquals(HealthRecorder.Phone, store.draft?.recorder)
            val context = assertIs<WatchContext.Workout>(transport.lastContext())
            assertEquals(HealthRecorder.Phone, context.snapshot.recorder)
        }

    @Test
    fun heartCopiesIntoTheNextSnapshotAndAccumulatesTheBoundedSeries() =
        runTest {
            val store = MemoryDraftStore(draft(recorder = HealthRecorder.Watch))
            val transport = RecordingTransport()
            val phone = link(store, transport)

            assertTrue(phone.onHeartBytes(WatchWire.encodeHeart(HeartSample(t0, 100))))
            phone.onHeartBytes(WatchWire.encodeHeart(HeartSample(t0.plusSeconds(1), 101)))
            phone.onHeartBytes(WatchWire.encodeHeart(HeartSample(t0.plusSeconds(5), 102)))
            phone.publish(store.draft)

            val context = assertIs<WatchContext.Workout>(transport.lastContext())
            assertEquals(102, context.snapshot.heartRateBpm)
            assertEquals(
                listOf(HeartSample(t0, 100), HeartSample(t0.plusSeconds(5), 102)),
                phone.heartTracker.seriesFor("app-1"),
            )
            assertEquals(emptyList(), phone.heartTracker.seriesFor("app-2"))
        }

    @Test
    fun finishReadsTheWatchAssetWhenNoSideItemsArrived() =
        runTest {
            val store = MemoryDraftStore(draft(recorder = HealthRecorder.Watch))
            val transport = RecordingTransport()
            val samples =
                listOf(
                    HeartSample(t0, 100),
                    HeartSample(t0.plusSeconds(1), 101),
                    HeartSample(t0.plusSeconds(6), 103),
                )
            transport.heartSeriesBytes = WatchWire.encodeHeartSeries(HeartSeries("app-1", samples))
            val phone = link(store, transport)

            assertEquals(
                listOf(HeartSample(t0, 100), HeartSample(t0.plusSeconds(6), 103)),
                phone.seriesAtFinish("app-1"),
            )
        }

    @Test
    fun finishIgnoresAnAssetOfAnotherWorkout() =
        runTest {
            val store = MemoryDraftStore(draft(recorder = HealthRecorder.Watch))
            val transport = RecordingTransport()
            transport.heartSeriesBytes =
                WatchWire.encodeHeartSeries(HeartSeries("app-2", listOf(HeartSample(t0, 100))))
            val phone = link(store, transport)

            assertEquals(emptyList(), phone.seriesAtFinish("app-1"))
        }

    @Test
    fun applyReportsTheDraftOnceAndDuplicatesStaySilent() =
        runTest {
            val store = MemoryDraftStore(draft())
            val phone = link(store, RecordingTransport())
            val reported = mutableListOf<WorkoutDraft?>()
            phone.onDraftApplied = { reported.add(it) }
            val command = complete("c1", firstSet, t0)

            phone.apply(listOf(command))
            phone.apply(listOf(command))

            assertEquals(1, reported.size)
            assertEquals(store.draft, reported.single())
            assertTrue(assertNotNull(reported.single()).exercises[0].sets[0].done)
        }

    @Test
    fun publishAfterApplyCarriesTheAppliedIds() =
        runTest {
            val store = MemoryDraftStore(draft())
            val transport = RecordingTransport()
            val phone = link(store, transport)

            phone.apply(listOf(complete("c1", firstSet, t0)))
            phone.publish(store.draft)

            val context = assertIs<WatchContext.Workout>(transport.lastContext())
            assertEquals(listOf("c1"), context.snapshot.applied)
            assertEquals(1, context.snapshot.setsDone)
            assertEquals(
                secondSet,
                context.snapshot.next
                    ?.target
                    ?.setId,
            )
        }
}
