package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.NewProgramRun
import dev.stammkneipe.makarra.model.ProgramPatch
import dev.stammkneipe.makarra.model.StartWeight
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** #161: `PATCH /api/programs/{id}` and the `replace` key of `POST /api/program-runs`, as openapi.json says. */
class ProgramWritesTest {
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
    fun updateProgramSendsOnlyTitleAndDescription() {
        server.enqueue(json(200, PROGRAM))
        val saved = runBlocking { api.updateProgram("own-1", ProgramPatch("Mein Plan", null)) }
        assertEquals("own-1", saved.id)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/programs/own-1", request.url.encodedPath)
        assertEquals(Json.parseToJsonElement("""{"title":"Mein Plan","description":null}"""), body(request))
    }

    @Test
    fun aBuiltinProgramIsAConflict() {
        server.enqueue(json(409, Fixtures.error("conflict", "A built-in program cannot be changed.")))
        val failure =
            assertFailsWith<ApiFailure.Conflict> {
                runBlocking { api.updateProgram("gzclp", ProgramPatch("x", null)) }
            }
        assertEquals("A built-in program cannot be changed.", failure.message)
    }

    @Test
    fun startSendsReplaceAndTheActiveRunIsAConflictWithItsId() {
        val active = """{"reason":"active_run","id":"r0"}"""
        server.enqueue(json(409, Fixtures.error("conflict", "Another run is active.", active)))
        server.enqueue(json(201, Fixtures.programRun("r1")))
        val body = NewProgramRun("app-1", "gzclp", listOf(1, 3, 5), progressive = true, replace = false)
        val failure = assertFailsWith<ApiFailure.Conflict> { runBlocking { api.startProgramRun(body) } }
        assertEquals("active_run", failure.body.details?.reason)
        assertEquals("r0", failure.body.details?.id)
        runBlocking { api.startProgramRun(body.copy(replace = true)) }

        val first = body(server.takeRequest())
        val second = body(server.takeRequest())
        val expected =
            """{"client_request_id":"app-1","program_id":"gzclp","weekdays":[1,3,5],"progressive":true,""" +
                """"replace":%s,"start_weights":[]}"""
        assertEquals(Json.parseToJsonElement(expected.format("false")), first)
        assertEquals(Json.parseToJsonElement(expected.format("true")), second)
    }

    @Test
    fun startWeightsGoOutAsTheContractNamesThem() {
        server.enqueue(json(201, Fixtures.programRun("r1")))
        val body =
            NewProgramRun(
                "app-2",
                "gzclp",
                listOf(1),
                progressive = true,
                replace = false,
                startWeights = listOf(StartWeight("squat", 82.5)),
            )

        runBlocking { api.startProgramRun(body) }

        val sent = body(server.takeRequest())
        val expected =
            """{"client_request_id":"app-2","program_id":"gzclp","weekdays":[1],"progressive":true,"replace":false,""" +
                """"start_weights":[{"exercise_id":"squat","weight_kg":82.5}]}"""
        assertEquals(Json.parseToJsonElement(expected), sent)
    }

    private fun json(
        code: Int,
        body: String,
    ) = MockResponse(code, headersOf("Content-Type", "application/json"), body)

    private fun body(request: RecordedRequest): JsonElement = Json.parseToJsonElement(request.body?.utf8().orEmpty())

    private companion object {
        val PROGRAM =
            """
            {"id":"own-1","builtin":false,"client_request_id":null,"title":"Mein Plan","description":null,
             "experience":"beginner","equipment":"gym","sessions_per_week":3,"weeks":8,"deload_week":null,
             "deload_load_percent":70,"display_title":"Mein Plan","display_description":null,"next_program_id":null,
             "workouts":[],"created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-01T00:00:00Z"}
            """.trimIndent()
    }
}
