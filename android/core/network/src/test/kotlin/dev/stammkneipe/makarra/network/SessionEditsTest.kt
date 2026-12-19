package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Cleared
import dev.stammkneipe.makarra.model.EntryOrder
import dev.stammkneipe.makarra.model.NewSessionExercise
import dev.stammkneipe.makarra.model.NewSet
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionChange
import dev.stammkneipe.makarra.model.SetPatch
import dev.stammkneipe.makarra.model.SetType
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
import kotlin.test.assertIs

/**
 * The edit routes of a logged workout (iOS `WorkoutEditor`) as openapi.json and the strict Zod bodies in
 * `src/set-schemas.ts` and `src/schemas.ts` take them: a PATCH carries only the keys it changes.
 */
class SessionEditsTest {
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
    fun readsOneSession() {
        server.enqueue(json(200, Fixtures.strengthSession))
        val session = runBlocking { api.session("s1") }
        assertIs<Session.Strength>(session)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/sessions/s1", request.url.encodedPath)
    }

    @Test
    fun aSessionPatchSendsOneField() {
        repeat(3) { server.enqueue(json(200, Fixtures.strengthSession)) }
        runBlocking {
            api.updateSession("s1", SessionChange.PerformedOn(CalendarDate("2026-12-06")))
            api.updateSession("s1", SessionChange.Notes(null))
            api.updateSession("s1", SessionChange.Order(listOf(EntryOrder("e2", 1), EntryOrder("e1", null))))
        }
        val date = server.takeRequest()
        assertEquals("PATCH", date.method)
        assertEquals("/api/sessions/s1", date.url.encodedPath)
        assertEquals(parse("""{"performed_on":"2026-12-06"}"""), body(date))
        assertEquals(parse("""{"notes":null}"""), body(server.takeRequest()))
        assertEquals(
            parse("""{"exercise_order":[{"id":"e2","superset":1},{"id":"e1","superset":null}]}"""),
            body(server.takeRequest()),
        )
    }

    @Test
    fun aSetPatchSendsOnlyTheChangedFields() {
        repeat(3) { server.enqueue(json(200, SET)) }
        val set =
            runBlocking {
                api.updateSet("t1", SetPatch(weightKg = 82.5))
                api.updateSet("t1", SetPatch(reps = 6, warmup = true))
                api.updateSet("t1", SetPatch(setType = SetType.Drop, rpe = Cleared(8.5), rir = Cleared(null)))
            }
        assertEquals(80.5, set.weightKg)
        val weight = server.takeRequest()
        assertEquals("PATCH", weight.method)
        assertEquals("/api/sets/t1", weight.url.encodedPath)
        assertEquals(parse("""{"weight_kg":82.5}"""), body(weight))
        assertEquals(parse("""{"reps":6,"warmup":true}"""), body(server.takeRequest()))
        assertEquals(parse("""{"set_type":"drop","rpe":8.5,"rir":null}"""), body(server.takeRequest()))
    }

    @Test
    fun anAppendedSetCarriesItsRole() {
        server.enqueue(json(201, SET))
        runBlocking { api.addSet("e1", NewSet(10, 20.0, distanceM = null, level = null), warmup = true) }
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/session-exercises/e1/sets", request.url.encodedPath)
        assertEquals(
            parse("""{"reps":10,"weight_kg":20.0,"distance_m":null,"level":null,"warmup":true}"""),
            body(request),
        )
    }

    @Test
    fun anExerciseIsAddedAndDeleted() {
        server.enqueue(json(201, ENTRY))
        server.enqueue(json(200, """{"deleted":true,"id":"e1"}"""))
        server.enqueue(json(200, """{"deleted":true,"id":"t1"}"""))
        runBlocking {
            val entry =
                NewSessionExercise(
                    "bench",
                    notes = null,
                    superset = null,
                    warmupSets = emptyList(),
                    sets = listOf(NewSet(8, 0.0, distanceM = null, level = null)),
                )
            api.addSessionExercise("s1", entry)
            api.deleteSessionExercise("e1")
            api.deleteSet("t1")
        }
        val add = server.takeRequest()
        assertEquals("POST", add.method)
        assertEquals("/api/sessions/s1/exercises", add.url.encodedPath)
        assertEquals(
            parse(
                """{"exercise_id":"bench","notes":null,"superset":null,"warmup_sets":[],
                   "sets":[{"reps":8,"weight_kg":0.0,"distance_m":null,"level":null}]}""",
            ),
            body(add),
        )
        val deleteEntry = server.takeRequest()
        assertEquals("DELETE", deleteEntry.method)
        assertEquals("/api/session-exercises/e1", deleteEntry.url.encodedPath)
        val deleteSet = server.takeRequest()
        assertEquals("DELETE", deleteSet.method)
        assertEquals("/api/sets/t1", deleteSet.url.encodedPath)
    }

    @Test
    fun aTemplateFromASessionSendsTheTitle() {
        server.enqueue(json(201, TEMPLATE))
        val template = runBlocking { api.templateFromSession("s1", "Push") }
        assertEquals("tpl1", template.id)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/sessions/s1/template", request.url.encodedPath)
        assertEquals(parse("""{"title":"Push"}"""), body(request))
    }

    private fun json(
        code: Int,
        body: String,
    ) = MockResponse(code, headersOf("Content-Type", "application/json"), body)

    private fun body(request: RecordedRequest): JsonElement = parse(request.body?.utf8().orEmpty())

    private fun parse(text: String): JsonElement = Json.parseToJsonElement(text)

    private companion object {
        const val SET =
            """{"id":"t1","set_number":1,"reps":8,"weight_kg":80.5,"duration_s":null,"distance_m":null,
                "level":null,"warmup":false,"set_type":"normal","rpe":null,"rir":null}"""

        const val ENTRY =
            """{"id":"e1","exercise_id":"bench","exercise_name":"Bench Press","exercise_name_de":"Bankdrücken",
                "exercise_display_name":"Bankdrücken","exercise_measure":"reps","exercise_equipment":null,
                "position":2,"notes":null,"superset":null,"warmup_sets":[],"sets":[]}"""

        const val TEMPLATE =
            """{"id":"tpl1","client_request_id":null,"title":"Push","notes":null,"weekdays":[],
                "weights":"progressive","paused":false,"exercises":[],
                "created_at":"2026-12-08T00:00:00Z","updated_at":"2026-12-08T00:00:00Z"}"""
    }
}
