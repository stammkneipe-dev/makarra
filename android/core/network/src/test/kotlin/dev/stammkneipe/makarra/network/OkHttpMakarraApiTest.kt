package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewSessionExercise
import dev.stammkneipe.makarra.model.NewSet
import dev.stammkneipe.makarra.model.NewStrengthSession
import dev.stammkneipe.makarra.model.PlanSeriesApplyRequest
import dev.stammkneipe.makarra.model.PlanSeriesPreviewRequest
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.ProfilePatch
import dev.stammkneipe.makarra.model.SeriesChange
import dev.stammkneipe.makarra.model.SeriesSource
import dev.stammkneipe.makarra.model.WorkoutType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.headersOf
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #149 acceptance on MockWebServer. Expected values come from the issue, PLAN.md section 6, and openapi.json. */
class OkHttpMakarraApiTest {
    private val server = MockWebServer()
    private var token: String? = "stk_v1_secret"
    private lateinit var api: OkHttpMakarraApi

    @BeforeTest
    fun start() {
        server.start()
        api =
            OkHttpMakarraApi(
                server.url("/").toString().trimEnd('/'),
                { token },
                { "es" },
                ClientVersion.phone("0.1.0", "1"),
            )
    }

    @AfterTest
    fun stop() = server.close()

    @Test
    fun aiProposalNeedsExplicitDecision() {
        val json = """{"text":"A","card":{"kind":"start","summary":"A","destructive":false,"token":"one"}}"""
        server.enqueue(MockResponse.Builder().body(json).build())
        val card = requireNotNull(runBlocking { api.aiSend("Plan", AiAnswers(2, "Gym", 2)) }.card)
        assertEquals("/api/coach/messages", server.takeRequest().url.encodedPath)
        assertEquals(1, server.requestCount)
        server.enqueue(MockResponse.Builder().body("""{"ok":true}""").build())
        assertTrue(runBlocking { api.aiDecision(card, true) }.ok)
        val request = server.takeRequest()
        assertEquals("/api/coach/confirm", request.url.encodedPath)
        assertEquals(Json.parseToJsonElement("""{"token":"one"}"""), body(request))
    }

    @Test
    fun aReadSendsBearerAndLanguage() {
        server.enqueue(json(200, profile("Henry", 3)))
        val profile = runBlocking { api.profile() }
        assertEquals("Henry", profile.displayName)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/profile", request.url.encodedPath)
        assertEquals("Bearer stk_v1_secret", request.headers["Authorization"])
        assertEquals("es", request.headers["Accept-Language"])
        assertEquals("android/0.1.0 (1)", request.headers["X-Makarra-Client"])
    }

    @Test
    fun aWeightOnlyPatchSendsOnlyWeightKg() {
        val row = """{"id":"w1","measured_on":"2026-12-08","weight_kg":81.5,"notes":"n","created_at":"x"}"""
        server.enqueue(json(200, row))
        val patched = runBlocking { api.updateBodyweightWeight("w1", 81.5) }
        assertEquals("n", patched.notes)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/bodyweight/w1", request.url.encodedPath)
        assertEquals("""{"weight_kg":81.5}""", request.body?.utf8())
    }

    @Test
    fun exerciseReadsAlsoSendLocale() {
        server.enqueue(json(200, """{"exercises":[${Fixtures.exercise("bench")}]}"""))
        server.enqueue(json(200, """{"programs":[]}"""))
        runBlocking {
            api.exercises("es")
            api.programs("es")
        }
        assertEquals("es", server.takeRequest().url.queryParameter("locale"))
        assertEquals("es", server.takeRequest().url.queryParameter("locale"))
    }

    @Test
    fun clearActiveGymUsesDeleteWithoutDeletingAGym() {
        server.enqueue(MockResponse.Builder().code(204).build())
        runBlocking { api.clearActiveGym() }
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/gyms/active", request.url.encodedPath)
        assertEquals("Bearer stk_v1_secret", request.headers["Authorization"])
    }

    @Test
    fun gymActiveIsOmittedUnlessAsked() {
        server.enqueue(json(200, """{"exercises":[]}"""))
        server.enqueue(json(200, """{"exercises":[]}"""))
        server.enqueue(json(200, """{"suggestions":[]}"""))
        server.enqueue(json(200, """{"ready_workouts":[{"id":"core","title":"Core","display_title":"Core"}]}"""))
        runBlocking {
            api.exercises("de")
            api.exercises("de", gym = "active")
            api.similarExercises("bench", gym = "active")
            api.readyWorkouts("de", gym = "active")
        }
        assertEquals(null, server.takeRequest().url.queryParameter("gym"))
        assertEquals("active", server.takeRequest().url.queryParameter("gym"))
        assertEquals("active", server.takeRequest().url.queryParameter("gym"))
        val ready = server.takeRequest().url
        assertEquals("/api/ready-workouts", ready.encodedPath)
        assertEquals("active", ready.queryParameter("gym"))
    }

    @Test
    fun similarExercisesReadsTheCatalogPath() {
        server.enqueue(json(200, """{"suggestions":[${Fixtures.exercise("bench")}]}"""))
        val suggestions = runBlocking { api.similarExercises("bench") }
        assertEquals(listOf("bench"), suggestions.map { it.id })
        assertEquals("/api/exercises/bench/similar", server.takeRequest().url.encodedPath)
    }

    @Test
    fun sessionListQuery() {
        server.enqueue(json(200, """{"sessions":[${Fixtures.bikeSession}]}"""))
        val sessions =
            runBlocking { api.sessions(WorkoutType.Bike, includeSwim = true, limit = 50, before = "2026-12-01") }
        assertEquals(listOf("b1"), sessions.map { it.id })
        val url = server.takeRequest().url
        assertEquals("bike", url.queryParameter("type"))
        assertEquals("swim", url.queryParameter("include"))
        assertEquals("50", url.queryParameter("limit"))
        assertEquals("2026-12-01", url.queryParameter("before"))
    }

    @Test
    fun aCreatedSessionIsNotAReplay() {
        server.enqueue(json(201, Fixtures.strengthSession))
        val created = runBlocking { api.createStrength(strength) }
        assertEquals("s1", created.value.id)
        assertFalse(created.replayed)
        val body = body(server.takeRequest())
        assertEquals(Json.parseToJsonElement(STRENGTH_BODY), body)
    }

    @Test
    fun aReplayReturnsTheExistingSession() {
        server.enqueue(json(200, Fixtures.strengthSession, "X-Idempotent-Replay" to "true"))
        val replay = runBlocking { api.createStrength(strength) }
        assertTrue(replay.replayed)
        assertEquals("s1", replay.value.id)
    }

    @Test
    fun aBikeSessionHasItsTypeAndNoExercises() {
        server.enqueue(json(201, Fixtures.bikeSession))
        runBlocking { api.createBike(NewBikeSession("app-b", CalendarDate("2026-12-06"), null, 45, 18.2, null)) }
        val body = body(server.takeRequest()).toString()
        assertTrue(body.contains(""""type":"bike""""), body)
        assertFalse(body.contains("exercises"), body)
    }

    @Test
    fun unauthorized() {
        server.enqueue(json(401, Fixtures.error("unauthorized", "Sign in.")))
        val failure = assertFailsWith<ApiFailure.Unauthorized> { runBlocking { api.profile() } }
        assertEquals(ErrorCode.Unauthorized, failure.body?.code)
    }

    @Test
    fun noTokenFailsWithoutARequest() {
        token = null
        assertFailsWith<ApiFailure.Unauthorized> { runBlocking { api.profile() } }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun conflictCarriesDetailsId() {
        val details = """{"id":"bw1","reason":"measured_on_taken"}"""
        server.enqueue(json(409, Fixtures.error("conflict", "Day taken.", details)))
        val failure = assertFailsWith<ApiFailure.Conflict> { runBlocking { api.deletePlan("p1") } }
        assertEquals("bw1", failure.body.details?.id)
        assertEquals("measured_on_taken", failure.body.details?.reason)
    }

    @Test
    fun unavailableParsesRetryAfterSeconds() {
        server.enqueue(json(503, Fixtures.error("internal", "Busy."), "Retry-After" to "30"))
        val failure = assertFailsWith<ApiFailure.Unavailable> { runBlocking { api.entitlement() } }
        assertEquals(30, failure.retryAfterSeconds)
    }

    @Test
    fun retryAfterAsADateIsNoSeconds() {
        server.enqueue(json(503, "", "Retry-After" to "Wed, 21 Oct 2026 07:28:00 GMT"))
        assertNull(assertFailsWith<ApiFailure.Unavailable> { runBlocking { api.entitlement() } }.retryAfterSeconds)
    }

    @Test
    fun otherStatusesMapByStatusAndCode() {
        val issues = """{"issues":[{"path":"title","message":"Required"}]}"""
        server.enqueue(json(400, Fixtures.error("validation", "Bad.", issues)))
        server.enqueue(json(403, Fixtures.error("forbidden", "Not yours.")))
        server.enqueue(json(404, Fixtures.error("not_found", "Gone.")))
        server.enqueue(json(500, Fixtures.error("internal", "Oops.")))
        server.enqueue(MockResponse(502, headersOf(), "<html>bad gateway</html>"))
        val validation = assertFailsWith<ApiFailure.Validation> { runBlocking { api.templates() } }
        assertEquals(
            "title",
            validation.body.details
                ?.issues
                ?.single()
                ?.path,
        )
        assertFailsWith<ApiFailure.Forbidden> { runBlocking { api.templates() } }
        assertFailsWith<ApiFailure.NotFound> { runBlocking { api.templates() } }
        assertEquals(500, assertFailsWith<ApiFailure.Http> { runBlocking { api.templates() } }.status)
        val proxy = assertFailsWith<ApiFailure.Http> { runBlocking { api.templates() } }
        assertEquals(502, proxy.status)
        assertNull(proxy.body)
    }

    @Test
    fun clientOutdatedCarriesTheBodyAndNotifies() {
        var seen: ApiFailure.ClientOutdated? = null
        api =
            OkHttpMakarraApi(
                server.url("/").toString().trimEnd('/'),
                { token },
                { "es" },
                ClientVersion.phone("0.1.0", "1"),
                { seen = it },
            )
        val store = "https://github.com/stammkneipe-dev/makarra/releases"
        val details = """{"platform":"android","minimum":"0.2.0","store_url":"$store"}"""
        server.enqueue(json(426, Fixtures.error("client_outdated", "Update.", details)))
        val failure = assertFailsWith<ApiFailure.ClientOutdated> { runBlocking { api.profile() } }
        assertEquals(ErrorCode.ClientOutdated, failure.body.code)
        assertEquals(store, failure.body.details?.storeUrl)
        assertEquals(failure, seen)
    }

    @Test
    fun aConnectionFailureIsNetwork() {
        val closed = ServerSocket(0).use { it.localPort }
        val offline =
            OkHttpMakarraApi(
                "http://127.0.0.1:$closed",
                { "stk_v1_secret" },
                { "de" },
                ClientVersion.phone("0.1.0", "1"),
            )
        assertFailsWith<ApiFailure.Network> { runBlocking { offline.profile() } }
    }

    @Test
    fun exchangeHandoffSendsNoBearer() {
        server.enqueue(json(200, """{"token":"stk_v1_new"}"""))
        val issued = runBlocking { api.exchangeHandoff("handoff-code", "Pixel 9") }
        assertEquals("stk_v1_new", issued.token)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/auth/app/exchange", request.url.encodedPath)
        assertNull(request.headers["Authorization"])
        assertEquals(Json.parseToJsonElement("""{"code":"handoff-code","device_name":"Pixel 9"}"""), body(request))
    }

    @Test
    fun noActiveRunIsNull() {
        server.enqueue(MockResponse(204, headersOf(), ""))
        server.enqueue(json(200, "null"))
        server.enqueue(json(200, """{"run":null}"""))
        server.enqueue(json(404, Fixtures.error("not_found", "No run.")))
        server.enqueue(json(200, """{"run":${Fixtures.programRun("r9")}}"""))
        runBlocking {
            repeat(4) { assertNull(api.currentProgramRun()) }
            assertEquals("r9", api.currentProgramRun()?.id)
        }
    }

    @Test
    fun deleteAccountSendsTheEmail() {
        server.enqueue(json(200, """{"deleted":true,"id":"u1"}"""))
        runBlocking { api.deleteAccount("henry@example.com") }
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals(Json.parseToJsonElement("""{"email":"henry@example.com"}"""), body(request))
    }

    @Test
    fun updatePlanStatusSendsSessionIdOnlyWhenSet() {
        server.enqueue(json(200, Fixtures.plan))
        server.enqueue(json(200, Fixtures.plan))
        runBlocking {
            api.updatePlanStatus("p1", PlanStatus.Done, "s1")
            api.updatePlanStatus("p1", PlanStatus.Skipped, null)
        }
        val done = server.takeRequest()
        assertEquals("PATCH", done.method)
        assertEquals("/api/plans/p1", done.url.encodedPath)
        assertEquals(Json.parseToJsonElement("""{"status":"done","session_id":"s1"}"""), body(done))
        assertEquals(Json.parseToJsonElement("""{"status":"skipped"}"""), body(server.takeRequest()))
    }

    @Test
    fun aMoveSendsTheDateAndRevision() {
        server.enqueue(json(200, Fixtures.plan))
        runBlocking { api.movePlan("p1", CalendarDate("2026-12-17"), "2026-12-16T10:00:00.000Z") }
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/plans/p1", request.url.encodedPath)
        assertEquals(
            Json.parseToJsonElement("""{"planned_on":"2026-12-17","expected_updated_at":"2026-12-16T10:00:00.000Z"}"""),
            body(request),
        )
    }

    @Test
    fun aSeriesPreviewSendsItsSourceChangeAndWeekStart() {
        server.enqueue(
            json(
                200,
                """{"preview":{"source":{"kind":"program","id":"r1","title":"GZCLP"},"change":""" +
                    """{"kind":"weekdays","weekdays":[2,4]},"revision":"rev","today":"2026-12-14"}}""",
            ),
        )
        runBlocking {
            api.previewPlanSeries(
                PlanSeriesPreviewRequest(
                    SeriesSource.Program("r1"),
                    SeriesChange.Weekdays(listOf(2, 4)),
                    CalendarDate("2026-12-07"),
                ),
            )
        }
        val request = server.takeRequest()
        assertEquals("/api/plan-series/preview", request.url.encodedPath)
        assertEquals(
            Json.parseToJsonElement(
                """{"source":{"kind":"program","program_run_id":"r1"},"change":""" +
                    """{"kind":"weekdays","weekdays":[2,4]},"week_start":"2026-12-07"}""",
            ),
            body(request),
        )
    }

    @Test
    fun aSeriesApplyAddsTheRevision() {
        server.enqueue(
            json(
                200,
                """{"applied":{"source":{"kind":"routine","template_id":"t1","title":"Beine"},"change":""" +
                    """{"kind":"weekdays","weekdays":[2]},"revision":"rev"}}""",
            ),
        )
        runBlocking {
            api.applyPlanSeries(
                PlanSeriesApplyRequest(
                    PlanSeriesPreviewRequest(
                        SeriesSource.Routine("t1"),
                        SeriesChange.Weekdays(listOf(2)),
                    ),
                    "rev",
                ),
            )
        }
        val request = server.takeRequest()
        assertEquals("/api/plan-series/apply", request.url.encodedPath)
        assertEquals(
            Json.parseToJsonElement(
                """{"source":{"kind":"routine","template_id":"t1"},"change":""" +
                    """{"kind":"weekdays","weekdays":[2]},"revision":"rev"}""",
            ),
            body(request),
        )
    }

    @Test
    fun planEditingIsNullOnAnOlderServer() {
        server.enqueue(json(404, Fixtures.error("not_found", "No route.")))
        runBlocking { assertNull(api.planEditing()) }
    }

    @Test
    fun aProfilePatchLeavesUnsetFieldsOut() {
        server.enqueue(json(200, profile("H", 4)))
        runBlocking { api.updateProfile(ProfilePatch(displayName = null, heightCm = null, weeklyStrengthTarget = 4)) }
        assertEquals(Json.parseToJsonElement("""{"weekly_strength_target":4}"""), body(server.takeRequest()))
    }

    private fun json(
        code: Int,
        body: String,
        vararg headers: Pair<String, String>,
    ): MockResponse {
        val all = listOf("Content-Type" to "application/json") + headers
        return MockResponse(code, headersOf(*all.flatMap { listOf(it.first, it.second) }.toTypedArray()), body)
    }

    private fun profile(
        name: String,
        target: Int,
    ) = """{"display_name":"$name","height_cm":null,"weekly_strength_target":$target,"latest_bodyweight":null}"""

    private fun body(request: RecordedRequest): JsonElement = Json.parseToJsonElement(request.body?.utf8().orEmpty())

    private companion object {
        val strength =
            NewStrengthSession(
                clientRequestId = "app-1",
                performedOn = CalendarDate("2026-12-07"),
                notes = null,
                exercises =
                    listOf(
                        NewSessionExercise(
                            exerciseId = "bench",
                            notes = null,
                            superset = null,
                            warmupSets = listOf(NewSet(5, 40.0, null, null, null, warmup = true)),
                            sets = listOf(NewSet(8, 80.0, null, null, null, warmup = false)),
                        ),
                    ),
            )

        /** `type` first, no `warmup` and no null `duration_s` on a set (the server's strict set body). */
        const val STRENGTH_BODY =
            """{"type":"strength","client_request_id":"app-1","performed_on":"2026-12-07","notes":null,""" +
                """"exercises":[{"exercise_id":"bench","notes":null,"superset":null,""" +
                """"warmup_sets":[{"reps":5,"weight_kg":40.0,"distance_m":null,"level":null}],""" +
                """"sets":[{"reps":8,"weight_kg":80.0,"distance_m":null,"level":null}]}]}"""
    }
}
