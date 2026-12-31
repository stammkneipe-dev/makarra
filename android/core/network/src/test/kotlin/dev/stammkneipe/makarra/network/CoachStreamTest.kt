package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.ApiFailure
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The coach stream contract: SSE events, the JSON fallback of today's worker, and offline reasons. */
class CoachStreamTest {
    private val server = MockWebServer()
    private lateinit var api: OkHttpMakarraApi

    @BeforeTest
    fun start() {
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        api = OkHttpMakarraApi(base, { "t" }, { "de" }, ClientVersion.phone("0.1.0", "1"))
    }

    @AfterTest
    fun stop() = server.close()

    private fun parse(text: String): List<CoachEvent> {
        val parser = CoachSseParser()
        return text.lines().mapNotNull(parser::feed) + listOfNotNull(parser.finish())
    }

    @Test
    fun theParserReadsEveryContractEventInOrder() {
        val events =
            parse(
                """
                event: status
                data: {"step":"thinking"}

                event: status
                data: {"step":"reading","tool":"list_plans"}

                event: delta
                data: {"text":"Hal"}

                event: delta
                data: {"text":"lo"}

                event: card
                data: {"kind":"tool","summary":"80 kg","destructive":false,"token":"k","title":"Körpergewicht eintragen"}

                event: done
                data: {"text":"Hallo","card":null}
                """.trimIndent(),
            )
        val card = AiCard("tool", "80 kg", false, "k", "Körpergewicht eintragen")
        assertEquals(
            listOf(
                CoachEvent.Status(CoachStep.Thinking),
                CoachEvent.Status(CoachStep.Reading),
                CoachEvent.Delta("Hal"),
                CoachEvent.Delta("lo"),
                CoachEvent.Card(card),
                CoachEvent.Done(AiReply("Hallo", null)),
            ),
            events,
        )
    }

    @Test
    fun theParserSkipsUnknownAndMalformedEvents() {
        val events =
            parse(
                """
                : keep-alive
                event: future
                data: {"x":1}

                event: delta
                data: not json

                event: status
                data: {"step":"dreaming"}

                event: delta
                data: {"text":"ok"}
                """.trimIndent(),
            )
        assertEquals(listOf<CoachEvent>(CoachEvent.Delta("ok")), events)
    }

    @Test
    fun theParserMapsOfflineReasons() {
        val events =
            listOf("daily_limit", "provider_limit", "provider_error", "new_reason").flatMap {
                parse("event: error\ndata: {\"code\":\"coach_offline\",\"reason\":\"$it\",\"retryAfter\":60}\n")
            }
        val reasons = events.map { assertIs<CoachEvent.Failed>(it).reason }
        assertEquals(
            listOf(
                CoachOffline.DailyLimit,
                CoachOffline.ProviderLimit,
                CoachOffline.ProviderError,
                CoachOffline.ProviderError,
            ),
            reasons,
        )
    }

    @Test
    fun aStreamingWorkerYieldsEventsAndGetsTheStreamAcceptHeader() {
        val body = "event: delta\ndata: {\"text\":\"Hi\"}\n\nevent: done\ndata: {\"text\":\"Hi\",\"card\":null}\n\n"
        server.enqueue(MockResponse(200, headersOf("Content-Type", "text/event-stream"), body))
        val events = runBlocking { api.aiStream("Hallo", null).toList() }
        assertEquals(listOf(CoachEvent.Delta("Hi"), CoachEvent.Done(AiReply("Hi", null))), events)
        val request = server.takeRequest()
        assertEquals("text/event-stream", request.headers["Accept"])
        assertEquals("/api/coach/messages", request.url.encodedPath)
    }

    @Test
    fun coachRequestsCarryOnlyTheMessageAndExplicitIntroFields() {
        fun body(
            message: String,
            answers: AiAnswers? = null,
            kickoff: Boolean = false,
        ): JsonObject {
            val reply = """{"text":"OK","card":null}"""
            server.enqueue(MockResponse(200, headersOf("Content-Type", "application/json"), reply))
            runBlocking { api.aiStream(message, answers, kickoff).toList() }
            val request = server.takeRequest()
            val sent = Json.parseToJsonElement(request.body?.utf8().orEmpty()).jsonObject
            assertTrue(sent.containsKey("id"))
            return JsonObject(sent - "id")
        }

        assertEquals(Json.parseToJsonElement("""{"message":"Hallo"}"""), body("Hallo"))
        assertEquals(Json.parseToJsonElement("""{"message":"","kickoff":"onboarding"}"""), body("", kickoff = true))
        assertEquals(
            Json.parseToJsonElement("""{"message":"Plan","onboarding":{"frequency":3,"equipment":"Gym","target":2}}"""),
            body("Plan", AiAnswers(3, "Gym", 2)),
        )
    }

    @Test
    fun todaysJsonWorkerYieldsOneDone() {
        val json = """{"text":"A","card":{"kind":"start","summary":"S","destructive":true,"token":"one"}}"""
        server.enqueue(MockResponse(200, headersOf("Content-Type", "application/json"), json))
        val events = runBlocking { api.aiStream("Plan", null).toList() }
        assertEquals(listOf<CoachEvent>(CoachEvent.Done(AiReply("A", AiCard("start", "S", true, "one")))), events)
    }

    @Test
    fun coachOfflineJsonBecomesAFailedEvent() {
        val json = """{"error":{"code":"coach_offline","reason":"daily_limit","retryAfter":3600}}"""
        server.enqueue(MockResponse(503, headersOf("Content-Type", "application/json"), json))
        val events = runBlocking { api.aiStream("x", null).toList() }
        assertEquals(listOf<CoachEvent>(CoachEvent.Failed(CoachOffline.DailyLimit)), events)
    }

    @Test
    fun aStreamThatStopsEarlyEndsAsProviderError() {
        val cut = "event: delta\ndata: {\"text\":\"Hi\"}\n\n"
        server.enqueue(MockResponse(200, headersOf("Content-Type", "text/event-stream"), cut))
        val events = runBlocking { api.aiStream("x", null).toList() }
        assertEquals(listOf(CoachEvent.Delta("Hi"), CoachEvent.Failed(CoachOffline.ProviderError)), events)
    }

    @Test
    fun missingConsentStillThrowsConflict() {
        val json = """{"error":{"code":"consent_required","message":"consent"}}"""
        server.enqueue(MockResponse(409, headersOf("Content-Type", "application/json"), json))
        assertFailsWith<ApiFailure> { runBlocking { api.aiStream("x", null).toList() } }
    }
}
