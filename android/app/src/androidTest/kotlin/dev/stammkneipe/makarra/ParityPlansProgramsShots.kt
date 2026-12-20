package dev.stammkneipe.makarra

import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.auth.MemoryTokenStore
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.training.ExerciseSources
import dev.stammkneipe.makarra.ui.training.kraftTab
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * PR screenshots for the plans and programs parity (not assertions beyond reaching each screen): the Kraft
 * tab with a running program and its menu, a finished program, the plan sheet, and the program list.
 * Files land in the app's external files dir as `parity-c-<name>.png`; `adb pull` copies them.
 */
class ParityPlansProgramsShots {
    @get:Rule
    val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val key = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)
    private val tokens = MemoryTokenStore().also { runBlocking { it.save(key) } }
    private val today = LocalDate.now(ZoneId.of("Europe/Berlin")).toString()

    @Volatile private var runJson = """{"run":null}"""

    @Volatile private var plans = """{"plans":[]}"""

    private val server =
        Interceptor { chain ->
            val request = chain.request()
            val (code, reply) =
                when ("${request.method} ${request.url.encodedPath}") {
                    "GET /api/profile" -> 200 to PROFILE
                    "GET /api/exercises" -> 200 to """{"exercises":[]}"""
                    "GET /api/plans" -> 200 to plans
                    "GET /api/templates" -> 200 to """{"templates":[$TEMPLATE_A,$TEMPLATE_B]}"""
                    "GET /api/programs" -> 200 to """{"programs":[$GZCLP,$OWN]}"""
                    "GET /api/program-runs/current" -> 200 to runJson
                    else -> 404 to """{"error":{"code":"not_found","message":"x"}}"""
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

    private fun show() {
        runBlocking { graph.session.restore() }
        val kraft = kraftTab(graph.liveWorkout(), graph::today, ExerciseSources(), graph.planning)
        compose.setContent {
            MakarraTheme {
                val state by graph.session.state.collectAsStateWithLifecycle()
                MakarraRoot(state, {}, {}, shell = ShellOptions(graph.catalog, mapOf(AppDestination.Today to kraft)))
            }
        }
    }

    private fun waitFor(label: String) = compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }

    private fun shot(name: String) {
        compose.waitForIdle()
        val dir = context.getExternalFilesDir(null) ?: return
        // uiAutomation captures black on a headless swiftshader AVD; the Compose root renders itself.
        // A menu or sheet is its own window: the last root is the one on top.
        val roots = compose.onAllNodes(isRoot())
        val bitmap = roots[roots.fetchSemanticsNodes().size - 1].captureToImage().asAndroidBitmap()
        java.io.File(dir, "parity-c-$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun runningProgramFirstWithItsMenu() {
        runJson = """{"run":${run("active", next = NEXT, summary = "null")}}"""
        show()
        waitFor("Als Nächstes: B")
        shot("kraft-run")
        compose.onNodeWithContentDescription("Plan bearbeiten").performClick()
        waitFor("Tage ändern")
        shot("run-menu")
        compose.onNodeWithText("Tage ändern").performClick()
        waitFor("An festen Tagen trainieren")
        shot("change-days")
    }

    @Test
    fun finishedProgramShowsTheSummary() {
        plans = """{"plans":[${plan(today)}]}"""
        runJson = """{"run":${run("completed", next = "null", summary = SUMMARY)}}"""
        show()
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Trainingsplan abgeschlossen"))
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Schließen"))
        shot("completion")
    }

    @Test
    fun planSheetAndProgramList() {
        show()
        waitFor("Heute ist nichts geplant")
        shot("kraft-empty")
        compose.onNodeWithText("Training planen").performClick()
        waitFor("Leer")
        shot("plan-source")
        compose.onNodeWithText("Push").performClick()
        waitFor("Wann")
        compose.onNodeWithText("Datum").performClick()
        shot("plan-editor")
        compose.onNodeWithContentDescription("Abbrechen").performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Trainingsplan wählen"))
        compose.onNodeWithText("Trainingsplan wählen").performClick()
        waitFor("Meine Pläne")
        shot("program-list")
        compose.onNodeWithText("Aus Vorlagen zusammenstellen").performClick()
        waitFor("Trainings im Wechsel")
        compose.onNodeWithText("Training hinzufügen").performClick()
        compose.onAllNodesWithText("Push")[0].performClick()
        shot("composer")
        compose.onNode(hasContentDescription("Abbrechen")).performClick()
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val PROFILE =
            """{"display_name":"Henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"""
        const val NEXT =
            """{"number":5,"week":2,"workout_title":"B","deload":false,"plan_id":null,"planned_on":null}"""
        const val SUMMARY =
            """{"sessions_done":36,"volume_kg":52300,"lifts":[{"exercise_id":"squat","exercise_name":"Squat",""" +
                """"exercise_name_de":"Kniebeuge","exercise_display_name":"Kniebeuge","start_weight_kg":60,""" +
                """"last_lifted_kg":97.5,"gained_kg":37.5}]}"""
        const val GZCLP =
            """{"id":"gzclp","builtin":true,"client_request_id":null,"title":"GZCLP","description":null,""" +
                """"experience":"beginner","equipment":"gym","sessions_per_week":3,"weeks":12,"deload_week":null,""" +
                """"deload_load_percent":70,"display_title":"GZCLP","display_description":null,""" +
                """"next_program_id":null,"workouts":[],""" +
                """"created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-01T00:00:00Z"}"""
        const val OWN =
            """{"id":"own","builtin":false,"client_request_id":null,"title":"Mein Split","description":null,""" +
                """"experience":"beginner","equipment":"gym","sessions_per_week":2,"weeks":8,"deload_week":null,""" +
                """"deload_load_percent":70,"display_title":"Mein Split","display_description":null,""" +
                """"next_program_id":null,"workouts":[],""" +
                """"created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-01T00:00:00Z"}"""
        const val TEMPLATE_A =
            """{"id":"t1","client_request_id":"app-t1","title":"Push","notes":null,"weekdays":[],""" +
                """"weights":"progressive","paused":false,"exercises":[{"id":"te1","exercise_id":"bench",""" +
                """"exercise_name":"Bench press","exercise_name_de":"Bankdrücken","exercise_display_name":"Bankdrücken",""" +
                """"exercise_measure":"reps","position":0,"notes":null,"superset":null,"warmup_sets":[],""" +
                """"sets":[{"id":"s1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,""" +
                """"distance_m":null,"level":null,"warmup":false}]}],""" +
                """"created_at":"2026-12-09T00:00:00Z","updated_at":"2026-12-09T00:00:00Z"}"""
        const val TEMPLATE_B =
            """{"id":"t2","client_request_id":"app-t2","title":"Pull","notes":null,"weekdays":[],""" +
                """"weights":"progressive","paused":false,"exercises":[],""" +
                """"created_at":"2026-12-09T00:00:00Z","updated_at":"2026-12-09T00:00:00Z"}"""

        fun run(
            status: String,
            next: String,
            summary: String,
        ) = """{"id":"r1","client_request_id":"app-r","program_id":"gzclp","title":"GZCLP","status":"$status",""" +
            """"weekdays":[1,3,5],"progressive":true,"sessions_per_week":3,"weeks":12,"deload_week":null,""" +
            """"sessions_done":4,"sessions_total":36,"started_on":"2026-11-30","finished_on":null,"next":$next,""" +
            """"workouts":[],"exercises":[],"summary":$summary,""" +
            """"created_at":"2026-11-30T00:00:00Z","updated_at":"2026-12-07T00:00:00Z"}"""

        fun plan(on: String) =
            """{"id":"p1","client_request_id":null,"planned_on":"$on","title":"Push A","notes":null,""" +
                """"status":"planned","session_id":null,"exercises":[],""" +
                """"created_at":"2026-12-09T00:00:00Z","updated_at":"2026-12-09T00:00:00Z"}"""
    }
}
