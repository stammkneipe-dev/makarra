package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.data.PatchPlanPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.HealthSink
import dev.stammkneipe.makarra.model.HeartSample
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.ParkedEntry
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.WATCH_RECORD_VERSION
import dev.stammkneipe.makarra.model.WorkoutCommand
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.network.ClientVersion
import dev.stammkneipe.makarra.network.MakarraJson
import dev.stammkneipe.makarra.network.OkHttpMakarraApi
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** An [Outbox] in memory. */
class MemoryOutbox : Outbox {
    val entries = mutableListOf<OutboxEntry>()
    private val parkedEntries = mutableListOf<ParkedEntry>()

    override suspend fun enqueue(entry: OutboxEntry) {
        entries += entry
    }

    override suspend fun pending(): List<OutboxEntry> = entries.toList()

    override suspend fun markAttempt(
        id: LocalId,
        attempts: Int,
    ) = Unit

    override suspend fun remove(id: LocalId) {
        entries.removeAll { it.id == id }
    }

    override suspend fun park(
        id: LocalId,
        reason: String,
    ) {
        val entry = entries.firstOrNull { it.id == id } ?: return
        entries.remove(entry)
        parkedEntries += ParkedEntry(entry, reason)
    }

    override suspend fun parked(): List<ParkedEntry> = parkedEntries.toList()

    override suspend fun supersede(
        matches: (OutboxEntry) -> Boolean,
        replacement: OutboxEntry,
    ): Boolean {
        val stale = entries.filter(matches)
        if (stale.isEmpty()) return false
        entries.removeAll(stale.toSet())
        entries += replacement
        return true
    }
}

/**
 * Issue #159 acceptance through the real [OkHttpMakarraApi] on MockWebServer: what was sent is what the
 * server saw.
 */
class FinishWorkoutTest {
    private val server = MockWebServer()
    private val store = MemoryDraftStore()
    private val outbox = MemoryOutbox()
    private val clock = TestClock()
    private val reducer = DefaultWorkoutReducer()
    private lateinit var finish: FinishWorkout

    @Before
    fun start() {
        server.start()
        // No retry on a dropped connection, so the network case is one failed PATCH.
        val http =
            OkHttpClient
                .Builder()
                .retryOnConnectionFailure(false)
                .readTimeout(2, TimeUnit.SECONDS)
                .build()
        val api =
            OkHttpMakarraApi(
                server.url("/").toString().trimEnd('/'),
                { "stk_test" },
                { "de" },
                ClientVersion.phone("0.1.0", "1"),
                client = http,
            )
        finish = FinishWorkout(store, reducer, api, outbox, clock)
    }

    @After
    fun stop() = server.close()

    private fun reply(
        code: Int,
        body: String,
        vararg headers: Pair<String, String>,
    ) = server.enqueue(
        MockResponse
            .Builder()
            .code(code)
            .body(body)
            .apply { headers.forEach { (name, value) -> addHeader(name, value) } }
            .build(),
    )

    /** A free or plan workout with one done rep set. */
    private fun doneDraft(planId: String? = null): WorkoutDraft {
        val started = reducer.free(CalendarDate("2026-12-08"), "app-fixed", "Frei", clock.now).copy(planId = planId)
        val added = reducer.addExercise(started, exercise("bench"))
        val exercise = added.exercises[0]
        return reducer
            .reduce(added, WorkoutCommand.ToggleSet(exercise.id, exercise.sets[0].id), clock.now)
            .draft
    }

    private fun posts() = (0 until server.requestCount).map { server.takeRequest() }

    @Test
    fun aFailedPostKeepsTheDraftAndTheSameRequestIdThenTheRetryPostsIt() =
        runTest {
            store.draft = doneDraft()
            reply(503, """{"error":{"code":"internal","message":"busy"}}""", "Retry-After" to "5")

            val failed = finish.finish()

            assertIs<ApiFailure.Unavailable>(assertIs<FinishOutcome.Failed>(failed).failure)
            assertEquals("app-fixed", assertNotNull(store.draft).clientRequestId)

            assertNull(finish.takePostedSessionId())
            reply(201, SESSION)
            assertEquals(FinishOutcome.Posted, finish.finish())
            assertNull(store.draft)
            // "Als Vorlage speichern" posts to the server's id, handed out once.
            assertEquals("s1", finish.takePostedSessionId())
            assertNull(finish.takePostedSessionId())
            val sent = posts().map { it.body?.utf8().orEmpty() }
            assertEquals(2, sent.size)
            sent.forEach { assertTrue(it.contains(""""client_request_id":"app-fixed""""), it) }
        }

    @Test
    fun aReplayed200ClearsTheDraftAndCreatesNothingElse() =
        runTest {
            store.draft = doneDraft()
            reply(200, SESSION, "X-Idempotent-Replay" to "true")

            assertEquals(FinishOutcome.Posted, finish.finish())

            assertNull(store.draft)
            assertEquals(1, server.requestCount)
            assertEquals(emptyList(), outbox.entries)
        }

    @Test
    fun discardMakesLoadNullAndSendsNothing() =
        runTest {
            store.draft = doneDraft()

            finish.discard()

            assertNull(store.load())
            assertEquals(0, server.requestCount)
        }

    @Test
    fun nothingDoneIsNothingToPostAndKeepsTheDraft() =
        runTest {
            val free = reducer.free(CalendarDate("2026-12-08"), "app-x", "Frei", clock.now)
            val open = reducer.addExercise(free, exercise())
            store.draft = open

            assertEquals(FinishOutcome.NothingToPost, finish.finish())

            assertEquals(open, store.draft)
            assertEquals(0, server.requestCount)
        }

    @Test
    fun aPlanIsMarkedDoneWithTheSession() =
        runTest {
            store.draft = doneDraft(planId = "p1")
            reply(201, SESSION)
            reply(200, PLAN)

            assertEquals(FinishOutcome.Posted, finish.finish())

            val (post, patch) = posts()
            assertEquals("/api/sessions", post.url.encodedPath)
            assertEquals("PATCH", patch.method)
            assertEquals("/api/plans/p1", patch.url.encodedPath)
            assertTrue(
                patch.body
                    ?.utf8()
                    .orEmpty()
                    .contains(""""session_id":"s1""""),
            )
            assertNull(store.draft)
            assertEquals(emptyList(), outbox.entries)
        }

    @Test
    fun aPlanPatchNetworkFailureQueuesPatchPlanAndStillClearsTheDraft() =
        runTest {
            store.draft = doneDraft(planId = "p1")
            reply(201, SESSION)
            // The connection drops before the PATCH is answered: OkHttp reports an IOException.
            server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build())

            assertEquals(FinishOutcome.Posted, finish.finish())

            assertNull(store.draft)
            val entry = outbox.entries.single()
            assertEquals(OutboxKind.PatchPlan, entry.kind)
            assertEquals(
                PatchPlanPayload("p1", PlanStatus.Done, "s1"),
                MakarraJson.decodeFromString(PatchPlanPayload.serializer(), entry.payloadJson),
            )
        }

    @Test
    fun aPlanPatch409QueuesNothingClearsTheDraftAndSaysWhyOnce() =
        runTest {
            store.draft = doneDraft(planId = "p1")
            reply(201, SESSION)
            reply(409, """{"error":{"code":"conflict","message":"Plan is already done."}}""")

            assertEquals(FinishOutcome.Posted, finish.finish())

            assertNull(store.draft)
            assertEquals(emptyList(), outbox.entries)
            assertEquals("Plan is already done.", finish.takePlanNotice())
            assertNull(finish.takePlanNotice())
        }

    /** Records each strength write in [events] so order against the Saved publish is visible (#169). */
    private class RecordingHealth(
        private val events: MutableList<String>,
    ) : HealthSink {
        var heartRate: List<HeartSample> = emptyList()
        var version: Long? = null
        var clientRequestId: String? = null

        override suspend fun writeStrength(
            clientRequestId: String,
            start: Instant,
            end: Instant,
            title: String,
            heartRate: List<HeartSample>,
            version: Long,
        ) {
            events += "health"
            this.clientRequestId = clientRequestId
            this.heartRate = heartRate
            this.version = version
        }

        override suspend fun writeStrength(
            clientRequestId: String,
            start: Instant,
            end: Instant,
            title: String,
            heartRate: List<HeartSample>,
        ) = writeStrength(clientRequestId, start, end, title, heartRate, 1L)

        override suspend fun writeBike(
            clientRequestId: String,
            start: Instant,
            end: Instant,
            distanceKm: Double?,
            kcal: Int?,
        ) = Unit

        override suspend fun writeSwim(
            clientRequestId: String,
            start: Instant,
            end: Instant,
            distanceM: Int?,
            poolLengthM: Int?,
            kcal: Int?,
        ) = Unit

        override suspend fun writeWeight(
            clientRequestId: String,
            measuredOn: CalendarDate,
            weightKg: Double,
        ) = Unit
    }

    @Test
    fun aWatchWorkoutPublishesSavedThenWritesHealthWithItsSeriesAtVersionTwo() =
        runTest {
            val events = mutableListOf<String>()
            val health = RecordingHealth(events)
            val samples =
                listOf(
                    HeartSample(clock.now.plusSeconds(5), 110),
                    HeartSample(clock.now.plusSeconds(30), 121),
                )
            val watchFinish =
                FinishWorkout(
                    store,
                    reducer,
                    OkHttpMakarraApi(
                        server.url("/").toString().trimEnd('/'),
                        { "stk_test" },
                        { "de" },
                        ClientVersion.phone("0.1.0", "1"),
                        client = OkHttpClient(),
                    ),
                    outbox,
                    clock,
                    FinishHealth(
                        health,
                        heartSeries = { samples },
                        beforeHealth = { events += "saved" },
                    ),
                )
            store.draft = doneDraft().copy(recorder = HealthRecorder.Watch)
            reply(201, SESSION)

            assertEquals(FinishOutcome.Posted, watchFinish.finish())

            assertEquals(listOf("saved", "health"), events)
            assertEquals(samples, health.heartRate)
            assertEquals(WATCH_RECORD_VERSION, health.version)
            assertEquals("app-fixed", health.clientRequestId)
        }

    @Test
    fun a401KeepsTheDraftForTheSignOutPath() =
        runTest {
            store.draft = doneDraft()
            reply(401, """{"error":{"code":"unauthorized","message":"no"}}""")

            assertIs<ApiFailure.Unauthorized>(assertIs<FinishOutcome.Failed>(finish.finish()).failure)

            assertNotNull(store.draft)
        }

    private companion object {
        const val SESSION =
            """{"id":"s1","type":"strength","client_request_id":"app-fixed","performed_on":"2026-12-08",""" +
                """"notes":null,"created_at":"2026-12-08T18:00:00Z","updated_at":"2026-12-08T18:00:00Z",""" +
                """"exercises":[]}"""
        const val PLAN =
            """{"id":"p1","client_request_id":null,"planned_on":"2026-12-08","title":"Push","notes":null,""" +
                """"status":"done","session_id":"s1","created_at":"2026-12-01T00:00:00Z",""" +
                """"updated_at":"2026-12-08T18:00:00Z","exercises":[]}"""
    }
}
