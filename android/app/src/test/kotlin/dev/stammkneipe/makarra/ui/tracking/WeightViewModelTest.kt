package dev.stammkneipe.makarra.ui.tracking

import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.data.CreateBodyweightPayload
import dev.stammkneipe.makarra.data.DeleteBodyweightPayload
import dev.stammkneipe.makarra.data.FlushResult
import dev.stammkneipe.makarra.data.OutboxFlusher
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.network.ClientVersion
import dev.stammkneipe.makarra.network.MakarraJson
import dev.stammkneipe.makarra.network.OkHttpMakarraApi
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.TestClock
import dev.stammkneipe.makarra.ui.planning.Load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

/** #163 acceptance on [WeightViewModel] with a fake API, and the 409 → PATCH path on MockWebServer. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class WeightViewModelTest {
    private val h = Harness()
    private val body = NewBodyweight(CalendarDate("2026-12-08"), 82.4, null)

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun measuredOnTakenWithAnIdIsExactlyOnePatch() =
        runTest {
            h.api.createReply = { throw conflict("measured_on_taken", "w-old") }
            val model = WeightViewModel(h.deps)

            assertEquals(WeightOutcome.Saved, model.save(body))

            assertEquals(listOf("createBodyweight", "updateBodyweight w-old"), h.api.calls)
            assertEquals(listOf("w-old" to body), h.api.patched)
        }

    @Test
    fun aFailedPatchFailsAndDoesNotLoop() =
        runTest {
            h.api.createReply = { throw conflict("measured_on_taken", "w-old") }
            val refused = conflict("other", null)
            h.api.updateReply = { _, _ -> throw refused }
            val model = WeightViewModel(h.deps)

            val outcome = assertIs<WeightOutcome.Failed>(model.save(body))

            assertSame(refused, outcome.failure)
            assertEquals(listOf("createBodyweight", "updateBodyweight w-old"), h.api.calls)
        }

    @Test
    fun conflictWithoutAnIdFailsWithoutASecondRow() =
        runTest {
            h.api.createReply = { throw conflict("measured_on_taken", null) }
            val model = WeightViewModel(h.deps)

            val outcome = assertIs<WeightOutcome.Failed>(model.save(body))

            assertIs<ApiFailure.Conflict>(outcome.failure)
            assertEquals(listOf("createBodyweight"), h.api.calls)
            assertEquals(emptyList(), h.outbox.entries)
        }

    @Test
    fun outsideThirtyToThreeHundredKgNeverCallsTheApi() =
        runTest {
            val model = WeightViewModel(h.deps)
            assertEquals(WeightOutcome.OutOfRange, model.save(body.copy(weightKg = 29.0)))
            assertEquals(WeightOutcome.OutOfRange, model.save(body.copy(weightKg = 301.0)))
            assertEquals(WeightOutcome.OutOfRange, model.update("w1", body.copy(weightKg = 29.9)))

            model.open(null)
            model.change { it.copy(kg = "29") }
            model.submit()
            assertEquals(
                FormStatus.Invalid(R.string.weight_invalid),
                model.state.value.sheet
                    ?.status,
            )
            model.change { it.copy(kg = "301") }
            model.submit()
            assertEquals(
                FormStatus.Invalid(R.string.weight_invalid),
                model.state.value.sheet
                    ?.status,
            )

            assertEquals(emptyList(), h.api.calls)
        }

    @Test
    fun theBoundsThemselvesAreSent() =
        runTest {
            val model = WeightViewModel(h.deps)
            assertEquals(WeightOutcome.Saved, model.save(body.copy(weightKg = 30.0)))
            assertEquals(WeightOutcome.Saved, model.save(body.copy(weightKg = 300.0)))
            assertEquals(listOf(30.0, 300.0), h.api.created.map { it.weightKg })
        }

    @Test
    fun loadRendersTheServersTrendPointsAsSent() =
        runTest {
            val sent = trend()
            h.api.trendReply = { sent }
            h.api.bodyweightReply = { listOf(weighIn("w1", "2026-12-01", 82.4)) }
            val model = WeightViewModel(h.deps)

            model.load()

            // The chart and chips read this object; nothing on the device recomputes slope or delta.
            assertSame(sent, model.state.value.trend)
            assertEquals(listOf("trend 26", "bodyweight"), h.api.calls)
            assertEquals("-0.1", signedOneDecimal(sent.slopeKgPerWeek ?: 0.0, java.util.Locale.US))
            assertEquals("-1.3", signedOneDecimal(sent.windowDeltaKg ?: 0.0, java.util.Locale.US))
        }

    @Test
    fun trendWithoutLatestIsAnEmptyChart() =
        runTest {
            h.api.trendReply = { trend(points = emptyList(), latest = null) }
            val model = WeightViewModel(h.deps)

            model.load()

            assertEquals(
                emptyList(),
                model.state.value.trend
                    ?.points,
            )
            assertNull(
                model.state.value.trend
                    ?.latest,
            )
        }

    @Test
    fun loadTellsTheWidgetsTheTrend() =
        runTest {
            val sent = trend()
            h.api.trendReply = { sent }

            WeightViewModel(h.deps, h.widgets).load()

            assertSame(sent, h.widgets.trends.single())
        }

    @Test
    fun offlineSaveQueuesACreateAndOfflineListIsTheMirror() =
        runTest {
            h.api.createReply = { throw offline() }
            h.api.bodyweightReply = { throw offline() }
            h.api.trendReply = { throw offline() }
            h.mirror.bodyweight = listOf(weighIn("w1", "2026-12-01", 82.4))
            val model = WeightViewModel(h.deps)

            assertEquals(WeightOutcome.Queued, model.save(body))
            model.load()

            val queued = h.outbox.entries.single()
            assertEquals(OutboxKind.CreateBodyweight, queued.kind)
            val payload = MakarraJson.decodeFromString(CreateBodyweightPayload.serializer(), queued.payloadJson)
            assertEquals(body, payload.body)
            val shown = assertIs<Load.Ready<List<Bodyweight>>>(model.state.value.entries).value
            assertEquals(listOf("w1"), shown.map { it.id })
            assertNull(model.state.value.trend)
            assertEquals(true, model.state.value.offline)
        }

    @Test
    fun deleteCallsDeleteAndReloadsAndOfflineQueuesAndHides() =
        runTest {
            h.api.bodyweightReply = { listOf(weighIn("w1", "2026-12-01", 82.4), weighIn("w2", "2026-12-02", 82.0)) }
            val model = WeightViewModel(h.deps)

            model.delete("w1")
            assertEquals(listOf("deleteBodyweight w1", "trend 26", "bodyweight"), h.api.calls)

            h.api.deleteBodyweightReply = { throw offline() }
            model.delete("w2")

            val queued = h.outbox.entries.single()
            assertEquals(OutboxKind.DeleteBodyweight, queued.kind)
            val payload = MakarraJson.decodeFromString(DeleteBodyweightPayload.serializer(), queued.payloadJson)
            assertEquals("w2", payload.id)
            val shown = assertIs<Load.Ready<List<Bodyweight>>>(model.state.value.entries).value
            assertEquals(listOf("w1"), shown.map { it.id })
        }

    @Test
    fun editPatchesTheRowItOpened() =
        runTest {
            val model = WeightViewModel(h.deps)
            model.open(weighIn("w7", "2026-12-03", 81.0))
            model.change { it.copy(kg = "80,5", notes = "morgens") }
            model.submit()

            assertEquals(listOf("w7" to NewBodyweight(CalendarDate("2026-12-03"), 80.5, "morgens")), h.api.patched)
            assertNull(model.state.value.sheet)
        }
}

/** The same 409 → PATCH through the real HTTP client, and a queued create through the real flusher. */
class WeightOverHttpTest {
    private val server = MockWebServer()
    private lateinit var api: OkHttpMakarraApi

    @Before
    fun start() {
        server.start()
        api =
            OkHttpMakarraApi(
                server.url("/").toString().trimEnd('/'),
                { "stk_test" },
                { "de" },
                ClientVersion.phone("0.1.0", "1"),
                client = OkHttpClient(),
            )
    }

    @After
    fun stop() = server.close()

    private fun reply(
        code: Int,
        body: String,
    ) = server.enqueue(
        MockResponse
            .Builder()
            .code(code)
            .body(body)
            .build(),
    )

    private val taken =
        """{"error":{"code":"conflict","message":"Taken.","details":{"reason":"measured_on_taken","id":"w-old"}}}"""
    private val row =
        """{"id":"w-old","measured_on":"2026-12-08","weight_kg":82.4,"notes":null,""" +
            """"created_at":"2026-12-08T07:00:00Z"}"""

    @Test
    fun viewModelSendsOnePostThenOnePatchOfTheHolder() =
        runTest {
            reply(409, taken)
            reply(200, row)
            val outbox = MemoryOutbox()
            val deps = TrackingDeps(api, MemoryMirror(api), outbox, {}, TestClock()) {}

            val outcome = WeightViewModel(deps).save(NewBodyweight(CalendarDate("2026-12-08"), 82.4, null))

            assertEquals(WeightOutcome.Saved, outcome)
            assertEquals(2, server.requestCount)
            assertEquals("POST /api/bodyweight", server.takeRequest().let { "${it.method} ${it.url.encodedPath}" })
            val patch = server.takeRequest()
            assertEquals("PATCH /api/bodyweight/w-old", "${patch.method} ${patch.url.encodedPath}")
            assertEquals("""{"measured_on":"2026-12-08","weight_kg":82.4,"notes":null}""", patch.body?.utf8())
        }

    @Test
    fun aQueuedCreateBecomesOnePatchWhenTheFlusherSendsIt() =
        runTest {
            val outbox = MemoryOutbox()
            val deps = TrackingDeps(api, MemoryMirror(api), outbox, {}, TestClock()) {}
            deps.queue(
                OutboxKind.CreateBodyweight,
                CreateBodyweightPayload.serializer(),
                CreateBodyweightPayload(NewBodyweight(CalendarDate("2026-12-08"), 82.4, null)),
            )
            reply(409, taken)
            reply(200, row)

            assertEquals(FlushResult.Done, OutboxFlusher(outbox, api) {}.flush())

            assertEquals(2, server.requestCount)
            server.takeRequest()
            assertEquals("PATCH", server.takeRequest().method)
            assertEquals(emptyList(), outbox.entries)
        }
}
