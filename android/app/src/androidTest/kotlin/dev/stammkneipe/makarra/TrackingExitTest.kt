package dev.stammkneipe.makarra

import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.auth.MemoryTokenStore
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.progress.ProgressDeps
import dev.stammkneipe.makarra.ui.progress.progressTab
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Collections
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Phase 7 exit for #162 and #163 (PLAN.md section 17) on a device, through the real graph: a weigh-in whose
 * POST answers 409 `measured_on_taken` becomes one PATCH; a ride and a swim are one POST each; the history's
 * swim chip asks with `include=swim`. The server is an OkHttp interceptor.
 */
class TrackingExitTest {
    @get:Rule
    val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val key = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)
    private val tokens = MemoryTokenStore().also { runBlocking { it.save(key) } }
    private val today = LocalDate.now(ZoneId.of("Europe/Berlin")).toString()
    private val seen: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val sessions: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val server =
        Interceptor { chain ->
            val request = chain.request()
            val path = "${request.method} ${request.url.encodedPath}"
            val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            seen += "$path?${request.url.query.orEmpty()} $body"
            val (code, reply) =
                when (path) {
                    "GET /api/profile" -> 200 to PROFILE
                    "GET /api/bodyweight" -> 200 to """{"entries":[${weighIn("w1", 82.9)}]}"""
                    "GET /api/bodyweight/trend" -> 200 to trend()
                    "POST /api/bodyweight" -> 409 to TAKEN
                    "PATCH /api/bodyweight/w1" -> 200 to weighIn("w1", 82.4)
                    "GET /api/sessions" -> 200 to """{"sessions":[${sessions.joinToString(",")}]}"""
                    "POST /api/sessions" -> created(body)
                    else -> 404 to """{"error":{"code":"not_found","message":"$path"}}"""
                }
            Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("")
                .body(reply.toResponseBody("application/json".toMediaType()))
                .build()
        }

    private val db = Room.inMemoryDatabaseBuilder(context, MakarraDatabase::class.java).build()
    private val graph =
        AppGraph(context, tokens, "https://makarra.test", db, OkHttpClient.Builder().addInterceptor(server).build())

    @After
    fun close() = graph.close()

    private fun text(id: Int) = context.getString(id)

    private fun shown(label: String) = compose.onAllNodesWithText(label, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(label: String) = compose.waitUntil(TIMEOUT) { shown(label) }

    private fun tap(label: String) = compose.onAllNodesWithText(label).onFirst().performClick()

    /** The save button sits below the fields; with the keyboard up it may be scrolled out. */
    private fun save() =
        compose
            .onNodeWithText(text(R.string.tracking_save))
            .performScrollTo()
            .performClick()

    private fun show() {
        runBlocking { graph.session.restore() }
        val screens =
            mapOf(
                AppDestination.Progress to
                    progressTab(ProgressDeps(graph.stats, graph.tracking, graph.api, graph.healthImport, graph.widgets)),
            )
        compose.setContent {
            MakarraTheme {
                val state by graph.session.state.collectAsStateWithLifecycle()
                MakarraRoot(state, {}, {}, shell = ShellOptions(graph.catalog, screens))
            }
        }
    }

    /** A screenshot for the PR, in the app's external files; not an assertion. `adb pull` copies it. */
    private fun shot(name: String) {
        compose.waitForIdle()
        val dir = context.getExternalFilesDir(null) ?: return
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val file = java.io.File(dir, "p7-tracking-$name.png")
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun calls(prefix: String) = seen.filter { it.startsWith(prefix) }

    @Test
    fun weightConflictPatchesAndBikeSwimHistoryPost() {
        show()
        waitFor(text(R.string.destination_progress))
        tap(text(R.string.destination_progress))
        tap(text(R.string.progress_body))

        // Weight: the server's trend, then a weigh-in for a taken day → exactly one PATCH.
        waitFor(context.getString(R.string.weight_slope, "-0.1"))
        shot("weight")
        tap(text(R.string.weight_add))
        compose.onNodeWithText(text(R.string.weight_field_kg)).performTextInput("82,4")
        shot("weight-sheet")
        save()
        compose.waitUntil(TIMEOUT) { calls("PATCH").isNotEmpty() }
        waitFor(text(R.string.weight_add))
        assertEquals(1, calls("POST /api/bodyweight").size)
        assertEquals(1, calls("PATCH /api/bodyweight/w1").size)
        assertTrue(calls("PATCH").single().contains(""""weight_kg":82.4"""), calls("PATCH").single())

        // Bike: one POST with the form's minutes.
        tap(text(R.string.tracking_page_bike))
        waitFor(text(R.string.tracking_bike_new))
        tap(text(R.string.tracking_bike_new))
        waitFor(text(R.string.tracking_field_minutes))
        compose.onNodeWithText(text(R.string.tracking_field_km)).performTextInput("21,5")
        shot("bike-sheet")
        save()
        compose.waitUntil(TIMEOUT) { sessions.size == 1 }
        waitFor(context.getString(R.string.tracking_km, "21.5"))
        shot("bike")

        // Swim: one POST with the 25 m pool.
        tap(text(R.string.tracking_page_swim))
        waitFor(text(R.string.tracking_swim_new))
        tap(text(R.string.tracking_swim_new))
        waitFor(text(R.string.tracking_field_pool))
        shot("swim-sheet")
        save()
        compose.waitUntil(TIMEOUT) { sessions.size == 2 }
        val posts = calls("POST /api/sessions")
        assertEquals(2, posts.size)
        assertTrue(posts[0].contains(""""type":"bike"""") && posts[0].contains(""""distance_km":21.5"""), posts[0])
        assertTrue(posts[1].contains(""""type":"swim"""") && posts[1].contains(""""pool_length_m":25"""), posts[1])

        // Verlauf: the swim chip keeps include=swim.
        tap(text(R.string.progress_history))
        waitFor(text(R.string.tracking_filter_all))
        seen.clear()
        tap(text(R.string.tracking_filter_swim))
        compose.waitUntil(TIMEOUT) { calls("GET /api/sessions").isNotEmpty() }
        val query = calls("GET /api/sessions").first()
        assertTrue(query.contains("type=swim") && query.contains("include=swim"), query)
        shot("history")
    }

    private fun created(body: String): Pair<Int, String> {
        val type = if (body.contains(""""type":"swim"""")) "swim" else "bike"
        val id = "$type${sessions.size + 1}"
        val row =
            if (type == "bike") {
                """{"id":"$id","type":"bike","client_request_id":"app-$id","performed_on":"$today","notes":null,""" +
                    """"duration_min":45,"distance_km":21.5,"kcal":null,$STAMPS}"""
            } else {
                """{"id":"$id","type":"swim","client_request_id":"app-$id","performed_on":"$today","notes":null,""" +
                    """"duration_min":40,"distance_m":null,"pool_length_m":25,"kcal":null,$STAMPS}"""
            }
        sessions += row
        return 201 to row
    }

    private fun weighIn(
        id: String,
        kg: Double,
    ) = """{"id":"$id","measured_on":"$today","weight_kg":$kg,"notes":null,"created_at":"2026-12-09T07:00:00Z"}"""

    private fun trend(): String {
        val points =
            listOf("2026-11-10" to 84.0, "2026-11-24" to 83.4, "2026-12-01" to 83.1, today to 82.9)
                .mapIndexed { i, (on, kg) -> """{"id":"t$i","measured_on":"$on","weight_kg":$kg,"notes":null}""" }
        return """{"from":"2026-06-10","to":"$today","points":[${points.joinToString(",")}],""" +
            """"latest":${points.last()},"delta_kg":-0.2,"window_delta_kg":-1.1,"slope_kg_per_week":-0.137}"""
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val STAMPS = """"created_at":"2026-12-09T10:00:00Z","updated_at":"2026-12-09T10:00:00Z""""
        const val PROFILE =
            """{"display_name":"Henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"""
        const val TAKEN =
            """{"error":{"code":"conflict","message":"Für diesen Tag gibt es schon eine Wiegung.",""" +
                """"details":{"reason":"measured_on_taken","id":"w1"}}}"""
    }
}
