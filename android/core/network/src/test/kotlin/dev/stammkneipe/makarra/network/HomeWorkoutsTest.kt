package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramEquipment
import dev.stammkneipe.makarra.model.ReadyWorkoutPlan
import dev.stammkneipe.makarra.model.WorkoutCategory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR-037: old and new program payloads, the ready-workout list, and its plan call. */
class HomeWorkoutsTest {
    private val server = MockWebServer()
    private lateinit var api: OkHttpMakarraApi

    @BeforeTest
    fun start() {
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        api = OkHttpMakarraApi(base, { "stk_v1_x" }, { "de" }, ClientVersion.phone("0.1.0", "1"))
    }

    @AfterTest
    fun stop() = server.close()

    @Test
    fun anOldProgramDecodesWithoutTheNewFields() {
        val old = MakarraJson.decodeFromString(Program.serializer(), program("gzclp", "gym", extra = ""))
        assertNull(old.requires)
        assertEquals(emptyList(), old.categories)
        assertNull(old.workouts.single().estimatedMinutes)
    }

    @Test
    fun aHomeProgramCarriesCategoriesRequiresAndMinutes() {
        val extra = ""","categories":["home","hover"],"requires":[]"""
        val home = MakarraJson.decodeFromString(Program.serializer(), program("zuhause-ganzkoerper-1", "home", extra))
        assertEquals(ProgramEquipment.Home, home.equipment)
        assertEquals(listOf(WorkoutCategory.Home), home.categories)
        assertEquals(emptyList(), home.requires)
        assertEquals(30, home.workouts.single().estimatedMinutes)
    }

    @Test
    fun anUnknownRequirementCountsAsOtherSoTheFilterNeverOverpromises() {
        val extra = ""","categories":["dumbbells"],"requires":["dumbbell","trx"]"""
        val program = MakarraJson.decodeFromString(Program.serializer(), program("k", "dumbbells", extra))
        assertEquals(listOf(ExerciseEquipment.Dumbbell, ExerciseEquipment.Other), program.requires)
    }

    @Test
    fun aProgramWithAFutureEquipmentTagIsDropped() {
        val json = """{"programs":[${program("a", "gym", "")},${program("b", "outdoor", "")}]}"""
        assertEquals(listOf("a"), MakarraJson.decodeFromString(ProgramList.serializer(), json).programs.map { it.id })
    }

    @Test
    fun readyWorkoutsListAndPlan() {
        server.enqueue(json(200, """{"ready_workouts":[$READY]}"""))
        server.enqueue(json(201, Fixtures.plan))
        val listed = runBlocking { api.readyWorkouts("de") }
        assertEquals(listOf(WorkoutCategory.Home, WorkoutCategory.FullBody), listed.single().categories)
        assertEquals(15, listed.single().estimatedMinutes)
        val body = ReadyWorkoutPlan(CalendarDate("2026-12-19"), "app-1")
        val plan = runBlocking { api.planReadyWorkout("zuhause-ganzkoerper-15", body) }
        assertEquals("p1", plan.value.id)
        assertTrue(server.takeRequest().url.encodedPath == "/api/ready-workouts")
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/api/ready-workouts/zuhause-ganzkoerper-15/plan", post.url.encodedPath)
        assertEquals(
            Json.parseToJsonElement("""{"planned_on":"2026-12-19","client_request_id":"app-1"}"""),
            Json.parseToJsonElement(post.body?.utf8().orEmpty()),
        )
    }

    private fun json(
        code: Int,
        body: String,
    ) = MockResponse(code, headersOf("Content-Type", "application/json"), body)

    private fun program(
        id: String,
        equipment: String,
        extra: String,
    ): String {
        val minutes = if (extra.isEmpty()) "" else ""","estimated_minutes":30"""
        return """
            {"id":"$id","builtin":true,"client_request_id":null,"title":"T","description":null,
             "experience":"beginner","equipment":"$equipment","sessions_per_week":1,"weeks":8,"deload_week":null,
             "deload_load_percent":70,"display_title":"T","display_description":null,"next_program_id":null,
             "workouts":[{"id":"w1","position":1,"title":"A","display_title":"A","exercises":[]$minutes}],
             "created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-01T00:00:00Z"$extra}
            """.trimIndent()
    }

    private companion object {
        val READY =
            """
            {"id":"zuhause-ganzkoerper-15","title":"Zuhause Ganzkörper 15 min","description":null,
             "display_title":"Zuhause Ganzkörper 15 min","display_description":null,
             "categories":["home","full_body","future"],"requires":[],"estimated_minutes":15,
             "exercises":[{"id":"e1","exercise_id":"plank","exercise_name":"Plank","exercise_name_de":"Unterarmstütz",
               "exercise_display_name":"Unterarmstütz","exercise_measure":"time","exercise_equipment":"bodyweight",
               "position":1,"sets":2,"reps":1,"rest_seconds":30,"duration_s":30}]}
            """.trimIndent()
    }
}
