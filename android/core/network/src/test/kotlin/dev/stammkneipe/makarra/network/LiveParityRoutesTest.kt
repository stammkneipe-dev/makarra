package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Progression
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

/** The two routes the live workout gained for iOS parity: the per-exercise progression and save-as-template. */
class LiveParityRoutesTest {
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
    fun progressionReadsTheExercisePathAndItsSuggestion() {
        val suggestion = """{"kind":"add_weight","weight_kg":62.5,"reps":8,"sets":3}"""
        server.enqueue(json(200, """{"exercise_id":"bench","suggestion":$suggestion}"""))
        assertEquals(Progression.AddWeight(62.5, 8, 3), runBlocking { api.exerciseProgression("bench") })
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/exercises/bench/progression", request.url.encodedPath)
    }

    @Test
    fun aSuggestionKindNewerThanThisBuildIsNoSuggestion() {
        server.enqueue(json(200, """{"exercise_id":"bench","suggestion":{"kind":"deload","weight_kg":50.0}}"""))
        assertNull(runBlocking { api.exerciseProgression("bench") })
    }

    @Test
    fun aMissingExerciseIsNotFound() {
        server.enqueue(json(404, Fixtures.error("not_found", "Exercise not found.")))
        assertFailsWith<ApiFailure.NotFound> { runBlocking { api.exerciseProgression("gone") } }
    }

    @Test
    fun templateFromSessionPostsOnlyTheTitle() {
        server.enqueue(json(201, TEMPLATE))
        val template = runBlocking { api.templateFromSession("s1", "Push A") }
        assertEquals("Push A", template.title)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/sessions/s1/template", request.url.encodedPath)
        val sent = Json.parseToJsonElement(request.body?.utf8().orEmpty())
        assertEquals(Json.parseToJsonElement("""{"title":"Push A"}"""), sent)
    }

    @Test
    fun aSessionWithoutSetsIsAValidationFailureWithTheServerMessage() {
        server.enqueue(json(400, Fixtures.error("validation", "The session has no logged sets.")))
        val failure = assertFailsWith<ApiFailure.Validation> { runBlocking { api.templateFromSession("s1", "Leer") } }
        assertIs<ApiFailure.Validation>(failure)
        assertEquals("The session has no logged sets.", failure.body.message)
    }

    private fun json(
        code: Int,
        body: String,
    ) = MockResponse(code, headersOf("Content-Type", "application/json"), body)

    private companion object {
        const val TEMPLATE =
            """{"id":"t1","client_request_id":null,"title":"Push A","notes":null,"weekdays":[],""" +
                """"weights":"progressive","paused":false,"exercises":[],""" +
                """"created_at":"2026-12-19T10:00:00Z","updated_at":"2026-12-19T10:00:00Z"}"""
    }
}
