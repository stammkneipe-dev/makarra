package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.NewPlan
import dev.stammkneipe.makarra.model.NewProgram
import dev.stammkneipe.makarra.model.NewProgramWorkout
import dev.stammkneipe.makarra.model.ProgramRunPatch
import dev.stammkneipe.makarra.model.RepeatProgramRun
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateSet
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `POST /api/plans`, `POST`/`DELETE /api/programs`, and `PATCH /api/program-runs/{id}` as openapi.json says. */
class PlanAndRunWritesTest {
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
    fun createPlanSendsTheStrictPlanCreateShapeAndReadsAReplay() {
        server.enqueue(json(201, Fixtures.plan))
        server.enqueue(
            MockResponse(
                200,
                headersOf("Content-Type", "application/json", "X-Idempotent-Replay", "true"),
                Fixtures.plan,
            ),
        )
        val body = NewPlan("app-p", CalendarDate("2026-12-09"), "Push", null, listOf(BENCH, PLANK))

        val first = runBlocking { api.createPlan(body) }
        val second = runBlocking { api.createPlan(body) }

        assertEquals("p1", first.value.id)
        assertFalse(first.replayed)
        assertTrue(second.replayed)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/plans", request.url.encodedPath)
        val expected =
            """{"client_request_id":"app-p","planned_on":"2026-12-09","title":"Push","exercises":[""" +
                """{"exercise_id":"bench","notes":null,"superset":null,"warmup_sets":[],""" +
                """"sets":[{"reps":8,"weight_kg":60.0,"rest_seconds":120,"distance_m":null,"level":null}]},""" +
                """{"exercise_id":"plank","notes":null,"superset":null,"warmup_sets":[],""" +
                """"sets":[{"reps":1,"weight_kg":null,"rest_seconds":120,"duration_s":30,""" +
                """"distance_m":null,"level":null}]}]}"""
        assertEquals(Json.parseToJsonElement(expected), body(request))
    }

    @Test
    fun createProgramSendsTemplatesInOrder() {
        server.enqueue(json(201, PROGRAM))
        val body =
            NewProgram(
                "app-c",
                "Mein Plan",
                3,
                8,
                5,
                listOf(NewProgramWorkout("A", "t1"), NewProgramWorkout("B", "t2")),
            )

        val created = runBlocking { api.createProgram(body) }

        assertEquals("own-1", created.value.id)
        val request = server.takeRequest()
        assertEquals("/api/programs", request.url.encodedPath)
        val expected =
            """{"client_request_id":"app-c","title":"Mein Plan","sessions_per_week":3,"weeks":8,"deload_week":5,""" +
                """"workouts":[{"title":"A","template_id":"t1"},{"title":"B","template_id":"t2"}]}"""
        assertEquals(Json.parseToJsonElement(expected), body(request))
    }

    @Test
    fun deleteProgramIsADelete() {
        server.enqueue(json(200, """{"deleted":true}"""))
        runBlocking { api.deleteProgram("own-1") }
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/programs/own-1", request.url.encodedPath)
    }

    @Test
    fun eachRunPatchSendsOneKey() {
        repeat(4) { server.enqueue(json(200, Fixtures.programRun("r1"))) }
        runBlocking {
            api.updateProgramRun("r1", ProgramRunPatch.ChangeDays(listOf(5, 1, 3)))
            api.updateProgramRun("r1", ProgramRunPatch.SetProgressive(false))
            api.updateProgramRun("r1", ProgramRunPatch.End)
            api.updateProgramRun("r1", ProgramRunPatch.Dismiss)
        }
        val sent = List(4) { server.takeRequest() }
        assertTrue(sent.all { it.method == "PATCH" && it.url.encodedPath == "/api/program-runs/r1" })
        assertEquals(
            listOf(
                """{"weekdays":[1,3,5]}""",
                """{"progressive":false}""",
                """{"status":"ended"}""",
                """{"dismissed":true}""",
            ).map(Json::parseToJsonElement),
            sent.map(::body),
        )
    }

    @Test
    fun repeatSendsRepeatOfInsteadOfProgramId() {
        server.enqueue(json(201, Fixtures.programRun("r2")))
        val body = RepeatProgramRun("app-r", "r1", emptyList(), progressive = true, replace = false)

        runBlocking { api.repeatProgramRun(body) }

        val expected =
            """{"client_request_id":"app-r","repeat_of":"r1","weekdays":[],"progressive":true,"replace":false,""" +
                """"start_weights":[]}"""
        assertEquals(Json.parseToJsonElement(expected), body(server.takeRequest()))
    }

    private fun json(
        code: Int,
        body: String,
    ) = MockResponse(code, headersOf("Content-Type", "application/json"), body)

    private fun body(request: RecordedRequest): JsonElement = Json.parseToJsonElement(request.body?.utf8().orEmpty())

    private companion object {
        fun set(
            reps: Int,
            weight: Double?,
            durationS: Int?,
        ) = TemplateSet("", 1, reps, weight, 120, durationS, null, null, false)

        fun exercise(
            id: String,
            measure: ExerciseMeasure,
            set: TemplateSet,
        ) = TemplateExercise("", id, id, null, id, measure, 0, null, null, emptyList(), listOf(set))

        val BENCH = exercise("bench", ExerciseMeasure.Reps, set(8, 60.0, null))
        val PLANK = exercise("plank", ExerciseMeasure.Time, set(1, null, 30))

        val PROGRAM =
            """
            {"id":"own-1","builtin":false,"client_request_id":"app-c","title":"Mein Plan","description":null,
             "experience":"beginner","equipment":"gym","sessions_per_week":3,"weeks":8,"deload_week":5,
             "deload_load_percent":70,"display_title":"Mein Plan","display_description":null,"next_program_id":null,
             "workouts":[],"created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-01T00:00:00Z"}
            """.trimIndent()
    }
}
