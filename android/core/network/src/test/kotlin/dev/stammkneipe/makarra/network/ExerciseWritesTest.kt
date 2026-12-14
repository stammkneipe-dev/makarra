package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExercisePatch
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.OwnExerciseKind
import dev.stammkneipe.makarra.model.OwnExerciseWrite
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
import kotlin.test.assertNull

/** #154: `include_archived`, `POST /api/exercises`, and `PATCH /api/exercises/{id}` as openapi.json describes them. */
class ExerciseWritesTest {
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
    fun theDefaultListLeavesArchivedOut() {
        server.enqueue(json(200, """{"exercises":[]}"""))
        server.enqueue(json(200, """{"exercises":[]}"""))
        runBlocking {
            api.exercises("de")
            api.exercises("de", includeArchived = true)
        }
        assertNull(server.takeRequest().url.queryParameter("include_archived"))
        assertEquals("true", server.takeRequest().url.queryParameter("include_archived"))
    }

    @Test
    fun createSendsKindMusclesAndMeasure() {
        server.enqueue(json(201, Fixtures.exercise("own-1")))
        val created = runBlocking { api.createExercise(strength) }
        assertEquals("own-1", created.id)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/exercises", request.url.encodedPath)
        val expected =
            """
            {"name":"Beinpresse","kind":"strength","muscles":[{"muscle":"quads","role":"primary"}],
             "measure":"reps","equipment":"machine","notes":"Sitz 4"}
            """.trimIndent()
        assertEquals(Json.parseToJsonElement(expected), body(request))
    }

    @Test
    fun cardioHasNoMusclesOrMeasure() {
        server.enqueue(json(201, Fixtures.exercise("own-2", kind = "cardio")))
        runBlocking { api.createExercise(OwnExerciseWrite("Seilspringen", OwnExerciseKind.Cardio, null, " ")) }
        val expected = """{"name":"Seilspringen","kind":"cardio","equipment":null,"notes":null}"""
        assertEquals(Json.parseToJsonElement(expected), body(server.takeRequest()))
    }

    @Test
    fun aTakenNameIsAConflictWithItsReason() {
        val details = """{"reason":"own_name","id":"own-1"}"""
        server.enqueue(json(409, Fixtures.error("conflict", "Exercise exists.", details)))
        val failure = assertFailsWith<ApiFailure.Conflict> { runBlocking { api.createExercise(strength) } }
        assertEquals("own_name", failure.body.details?.reason)
        assertEquals("Exercise exists.", failure.message)
    }

    @Test
    fun aPatchSendsNoKind() {
        server.enqueue(json(200, Fixtures.exercise("own-1")))
        server.enqueue(json(200, Fixtures.exercise("own-1")))
        runBlocking {
            api.updateExercise("own-1", ExercisePatch.Details(strength))
            api.updateExercise("own-1", ExercisePatch.Archived(true))
        }
        val details = server.takeRequest()
        assertEquals("PATCH", details.method)
        assertEquals("/api/exercises/own-1", details.url.encodedPath)
        val expected =
            """
            {"name":"Beinpresse","muscles":[{"muscle":"quads","role":"primary"}],
             "measure":"reps","equipment":"machine","notes":"Sitz 4"}
            """.trimIndent()
        assertEquals(Json.parseToJsonElement(expected), body(details))
        assertEquals(Json.parseToJsonElement("""{"archived":true}"""), body(server.takeRequest()))
    }

    private fun json(
        code: Int,
        body: String,
    ) = MockResponse(code, headersOf("Content-Type", "application/json"), body)

    private fun body(request: RecordedRequest): JsonElement = Json.parseToJsonElement(request.body?.utf8().orEmpty())

    private companion object {
        val strength =
            OwnExerciseWrite(
                name = " Beinpresse ",
                kind = OwnExerciseKind.Strength(Muscle.Quads, ExerciseMeasure.Reps),
                equipment = ExerciseEquipment.Machine,
                notes = "Sitz 4",
            )
    }
}
