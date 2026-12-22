package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.StravaExportRequest
import dev.stammkneipe.makarra.model.StravaExportStatus
import dev.stammkneipe.makarra.model.StravaPreviewRequest
import dev.stammkneipe.makarra.model.StravaPreviewStatus
import dev.stammkneipe.makarra.model.StravaStartInput
import dev.stammkneipe.makarra.model.StravaVisibility
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The Strava connection, preview, export and disconnect routes as openapi.json describes them. */
class StravaTest {
    private val server = MockWebServer()
    private lateinit var api: OkHttpMakarraApi

    @BeforeTest
    fun start() {
        server.start()
        api =
            OkHttpMakarraApi(
                server.url("/").toString().trimEnd('/'),
                { "stk_v1_secret" },
                { "de" },
                ClientVersion.phone("0.1.0", "1"),
            )
    }

    @AfterTest
    fun stop() = server.close()

    @Test
    fun connectionReadsTheFlagAndState() {
        server.enqueue(
            json(
                200,
                """
                {"enabled":true,"connected":true,"connected_at":"2026-12-21T18:00:00.000Z",
                 "scope":"activity:write"}
                """,
            ),
        )
        val connection = runBlocking { api.stravaConnection() }
        assertEquals(true, connection.enabled)
        assertEquals(true, connection.connected)
        assertEquals("/api/strava/connection", server.takeRequest().url.encodedPath)
    }

    @Test
    fun previewSendsTheConfirmedValues() {
        server.enqueue(
            json(
                200,
                """
                {"preview":{"status":"ready","summary":{"sport":"WeightTraining","title":"Krafttraining",
                 "start":{"local":"2026-12-21T18:30","utc_offset_s":3600,"utc":"2026-12-21T17:30:00.000Z"},
                 "elapsed_s":2520,"distance_m":null}}}
                """,
            ),
        )
        val preview =
            runBlocking {
                api.stravaPreview(
                    StravaPreviewRequest(
                        sessionId = "session-1",
                        start = StravaStartInput("2026-12-21T18:30", 3600),
                        elapsedS = 2520,
                    ),
                )
            }
        assertEquals(StravaPreviewStatus.Ready, preview.status)
        assertEquals(2520, preview.summary?.elapsedS)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/strava/preview", request.url.encodedPath)
        assertEquals(
            Json.parseToJsonElement(
                """
                {"session_id":"session-1","start":{"local":"2026-12-21T18:30","utc_offset_s":3600},
                 "elapsed_s":2520}
                """,
            ),
            body(request),
        )
    }

    @Test
    fun exportPostsTheVisibilityAndReadsTheRecord() {
        server.enqueue(
            json(
                201,
                """
                {"export":{"id":"e1","session_id":"session-1","sport_type":"WeightTraining",
                 "visibility":"only_me","status":"sent","strava_activity_id":"21234316",
                 "created_at":"2026-12-21T18:00:00.000Z","updated_at":"2026-12-21T18:00:01.000Z"}}
                """,
            ),
        )
        val record =
            runBlocking {
                api.stravaExport(
                    StravaExportRequest(
                        sessionId = "session-1",
                        start = StravaStartInput("2026-12-21T18:30", 3600),
                        elapsedS = 2520,
                        visibility = StravaVisibility.OnlyMe,
                    ),
                )
            }
        assertEquals(StravaExportStatus.Sent, record.status)
        assertEquals("21234316", record.stravaActivityId)
        val request = server.takeRequest()
        assertEquals("/api/strava/exports", request.url.encodedPath)
        assertEquals("only_me", body(request).jsonObject["visibility"]?.toString()?.trim('"'))
    }

    @Test
    fun anAbsentRecordIsNull() {
        server.enqueue(
            json(404, """{"error":{"code":"not_found","message":"No such export."}}"""),
        )
        assertNull(runBlocking { api.stravaExportRecord("session-1") })
    }

    @Test
    fun disconnectDeletesTheConnection() {
        server.enqueue(json(200, """{"disconnected":true}"""))
        runBlocking { api.disconnectStrava() }
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/strava/connection", request.url.encodedPath)
    }

    private fun json(
        code: Int,
        text: String,
    ) = MockResponse(code, headersOf("Content-Type", "application/json"), text)

    private fun body(request: RecordedRequest): JsonElement = Json.parseToJsonElement(request.body?.utf8().orEmpty())
}
