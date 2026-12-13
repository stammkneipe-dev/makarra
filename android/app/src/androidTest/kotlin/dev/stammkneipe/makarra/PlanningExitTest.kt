package dev.stammkneipe.makarra

import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.auth.MemoryTokenStore
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.training.kraftTab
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
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Phase 6 exit (PLAN.md section 17) on a device, through the real graph: create a template (one
 * `client_request_id`), see today's plan, and start a program run where the server answers 409 `active_run`
 * first; `replace: true` is sent only after the dialog's confirm. The server is an OkHttp interceptor.
 */
class PlanningExitTest {
    @get:Rule
    val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val key = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)
    private val tokens = MemoryTokenStore().also { runBlocking { it.save(key) } }
    private val templatePosts = mutableListOf<String>()
    private val runPosts = mutableListOf<String>()
    private val today = LocalDate.now(ZoneId.of("Europe/Berlin")).toString()

    /** Set to drop every call like a phone without network. */
    @Volatile private var offline = false

    /** Two plans and one routine for the offline action test. */
    @Volatile private var twoPlans = false

    @Volatile private var routineExists = false

    /** What the fixture server has accepted, so a reload shows the replay. */
    @Volatile private var skipped = false

    @Volatile private var deleted = false

    @Volatile private var paused = false

    private val writes: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

    private val server =
        Interceptor { chain ->
            val request = chain.request()
            if (offline) throw IOException("offline")
            val path = "${request.method} ${request.url.encodedPath}"
            val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            val (code, reply) =
                when (path) {
                    "GET /api/profile" -> 200 to PROFILE
                    "GET /api/exercises" -> 200 to EXERCISES
                    "GET /api/plans" -> 200 to plansJson()
                    "GET /api/templates" -> 200 to templatesJson()
                    "PATCH /api/plans/p1" -> {
                        writes += path
                        skipped = true
                        200 to planJson("p1", today, "Push A", "skipped")
                    }
                    "DELETE /api/plans/p2" -> {
                        writes += path
                        deleted = true
                        200 to """{"deleted":true,"id":"p2"}"""
                    }
                    "PATCH /api/templates/t1" -> {
                        writes += path
                        paused = body.contains(""""paused":true""")
                        200 to routineJson()
                    }
                    "POST /api/templates" -> {
                        templatePosts += body
                        201 to TEMPLATE
                    }
                    "GET /api/programs" -> 200 to """{"programs":[$PROGRAM,$LIFTS]}"""
                    "GET /api/programs/gzclp" -> 200 to PROGRAM
                    "GET /api/programs/lifts" -> 200 to LIFTS
                    "GET /api/program-runs/current" -> 200 to """{"run":null}"""
                    "POST /api/program-runs" -> {
                        runPosts += body
                        if (body.contains(""""replace":false""")) 409 to ACTIVE_RUN else 201 to run()
                    }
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

    private fun shown(label: String) = compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()

    private fun shownPart(label: String) = compose.onAllNodesWithText(label, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** The Kraft section has a heading and a clickable row with the same text; open the row (it has the ›). */
    private fun openPlanning() = compose.onNode(hasText(text(R.string.planning_title)) and hasText("›")).performClick()

    private fun openPrograms() = compose.onNode(hasText(text(R.string.programs_title)) and hasText("›")).performClick()

    private fun waitFor(label: String) = compose.waitUntil(TIMEOUT) { shown(label) }

    private fun show() {
        runBlocking { graph.session.restore() }
        val kraft = kraftTab(graph.liveWorkout(), graph::today, graph::pickableExercises, graph.planning)
        compose.setContent {
            MakarraTheme {
                val state by graph.session.state.collectAsStateWithLifecycle()
                MakarraRoot(state, {}, {}, shell = ShellOptions(graph.catalog, mapOf(AppDestination.Kraft to kraft)))
            }
        }
    }

    /** A screenshot for the PR, in the app's external files; not an assertion. `adb pull` copies it. */
    private fun shot(name: String) {
        compose.waitForIdle()
        val dir = context.getExternalFilesDir(null) ?: return
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val file = java.io.File(dir, "p6-$name.png")
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The plans the fixture server holds: p1's status follows the accepted PATCH, p2 goes on DELETE. */
    private fun plansJson(): String {
        val rows =
            buildList {
                add(planJson("p1", today, "Push A", if (skipped) "skipped" else "planned"))
                if (twoPlans && !deleted) add(planJson("p2", today, "Pull B", "planned"))
            }
        return """{"plans":[${rows.joinToString(",")}]}"""
    }

    private fun templatesJson(): String =
        when {
            routineExists -> """{"templates":[${routineJson()}]}"""
            templatePosts.isEmpty() -> """{"templates":[]}"""
            else -> """{"templates":[$TEMPLATE]}"""
        }

    private fun routineJson(): String =
        """{"id":"t1","client_request_id":"app-t1","title":"Beine","notes":null,"weekdays":[1,4],""" +
            """"weights":"progressive","paused":$paused,"exercises":[],""" +
            """"created_at":"2026-12-09T00:00:00Z","updated_at":"2026-12-09T00:00:00Z"}"""

    @Test
    fun templatePlanAndProgramWithReplaceConfirm() {
        show()
        waitFor("Push A")

        // Plan list, then a new template with one exercise.
        openPlanning()
        waitFor(text(R.string.planning_templates))
        shot("plan-list")
        compose.onNodeWithContentDescription(text(R.string.planning_template_new)).performClick()
        compose.onNodeWithText(text(R.string.planning_template_title)).performTextInput("Beine")
        compose.onNodeWithText(text(R.string.planning_add_exercise)).performClick()
        waitFor("Bankdrücken")
        compose.onNodeWithText("Bankdrücken").performClick()
        waitFor(context.getString(R.string.planning_sets, 3))
        shot("template-editor")
        compose.onNodeWithText(text(R.string.planning_save)).performClick()
        compose.waitUntil(TIMEOUT) { templatePosts.size == 1 }
        waitFor("Beine")
        assertTrue(templatePosts.single().contains(""""client_request_id":"app-"""), templatePosts.single())

        // Back to Kraft, then the programs.
        compose.onNodeWithContentDescription(text(R.string.catalog_back)).performClick()
        waitFor(text(R.string.programs_title))
        openPrograms()
        waitFor("GZCLP")
        shot("program-list")
        compose.onNodeWithText("GZCLP").performClick()
        waitFor(text(R.string.programs_start))
        compose.onNodeWithContentDescription(weekday(1)).performClick()
        compose.onNodeWithContentDescription(weekday(3)).performClick()
        compose.onNodeWithText(text(R.string.programs_start)).performClick()

        // 409 active_run: the dialog asks, nothing else is sent until confirm.
        waitFor(text(R.string.programs_replace_title))
        shot("replace-dialog")
        assertEquals(1, runPosts.size)
        assertTrue(runPosts[0].contains(""""replace":false"""), runPosts[0])
        compose.onNodeWithText(text(R.string.programs_replace_confirm)).performClick()
        compose.waitUntil(TIMEOUT) { runPosts.size == 2 }
        assertTrue(runPosts[1].contains(""""replace":true"""), runPosts[1])
        val id = Regex(""""client_request_id":"([^"]+)"""")
        assertEquals(id.find(runPosts[0])?.groupValues?.get(1), id.find(runPosts[1])?.groupValues?.get(1))
    }

    /** #217: offline the plan list is the last mirror with a hint; the start sends typed start weights. */
    @Test
    fun plansOfflineFromTheMirrorAndStartWeights() {
        show()
        waitFor("Push A")
        openPlanning()
        waitFor(text(R.string.planning_templates))

        offline = true
        compose.onNodeWithContentDescription(text(R.string.catalog_back)).performClick()
        waitFor(text(R.string.planning_title))
        openPlanning()
        waitFor(text(R.string.planning_offline_list))
        assertTrue(shown("Push A"))
        assertTrue(compose.onAllNodesWithText(text(R.string.planning_error_offline)).fetchSemanticsNodes().isEmpty())
        shot("plans-offline")

        offline = false
        compose.onNodeWithContentDescription(text(R.string.catalog_back)).performClick()
        waitFor(text(R.string.programs_title))
        openPrograms()
        waitFor("Lifts")
        compose.onNodeWithText("Lifts").performClick()
        waitFor(text(R.string.programs_start_weights))
        val squat = compose.onNodeWithText(context.getString(R.string.programs_weight_field, "Kniebeuge"))
        squat.performScrollTo().performTextInput("82,5")
        compose.onNodeWithContentDescription(weekday(2)).performClick()
        shot("start-weights")
        compose.onNodeWithText(text(R.string.programs_start)).performScrollTo().performClick()
        compose.waitUntil(TIMEOUT) { runPosts.isNotEmpty() }
        assertTrue(runPosts[0].contains(""""start_weights":[{"exercise_id":"squat","weight_kg":82.5}]"""), runPosts[0])
    }

    /** #217: the plan card's Start button opens the live workout with that plan. */
    @Test
    fun planCardStartOpensTheLiveWorkoutWithThePlan() {
        show()
        waitFor("Push A")
        openPlanning()
        waitFor(text(R.string.planning_start))

        compose.onAllNodesWithText(text(R.string.planning_start))[0].performClick()

        compose.waitUntil(TIMEOUT) { runBlocking { graph.drafts.load()?.planId } == "p1" }
        assertTrue(
            runBlocking {
                graph.drafts
                    .load()
                    ?.exercises
                    ?.isNotEmpty() == true
            },
        )
    }

    /**
     * #217: skip, delete, and routine pause are durable offline. They show over the mirror after a
     * restart of the list and go out in order when the server is back.
     */
    @Test
    fun offlineSkipDeletePauseSurviveARestartAndReplay() {
        twoPlans = true
        routineExists = true
        show()
        waitFor("Push A")
        openPlanning()
        waitFor("Beine")

        offline = true
        compose.onNodeWithContentDescription(context.getString(R.string.planning_routine_active, "Beine")).performClick()
        compose.onAllNodesWithText(text(R.string.planning_skip))[0].performClick()
        compose.onAllNodesWithText(text(R.string.planning_delete))[1].performClick()

        compose.waitUntil(TIMEOUT) {
            runBlocking { graph.outbox.pending().map { it.kind } } ==
                listOf(OutboxKind.PatchTemplate, OutboxKind.PatchPlan, OutboxKind.DeletePlan)
        }
        assertTrue(shownPart(text(R.string.planning_status_skipped)))
        assertFalse(shown("Pull B"))
        shot("plan-actions-offline")

        // Restart of the list: a new ViewModel reads the same durable queue over the mirror.
        compose.onNodeWithContentDescription(text(R.string.catalog_back)).performClick()
        waitFor(text(R.string.planning_title))
        openPlanning()
        waitFor(text(R.string.planning_offline_list))
        assertTrue(shownPart(text(R.string.planning_status_skipped)))
        assertFalse(shown("Pull B"))
        compose.onNodeWithContentDescription(context.getString(R.string.planning_routine_active, "Beine")).assertIsOff()

        // Reconnect: the next load flushes in order, then reads the replayed server rows.
        offline = false
        compose.onNodeWithContentDescription(text(R.string.catalog_back)).performClick()
        waitFor(text(R.string.planning_title))
        openPlanning()
        compose.waitUntil(TIMEOUT) { writes.size == 3 }
        assertEquals(
            listOf("PATCH /api/templates/t1", "PATCH /api/plans/p1", "DELETE /api/plans/p2"),
            writes.toList(),
        )
        compose.waitUntil(TIMEOUT) { runBlocking { graph.outbox.pending().isEmpty() } }
        waitFor(text(R.string.planning_templates))
        assertFalse(shown("Pull B"))
    }

    private fun weekday(day: Int): String =
        java.time.DayOfWeek
            .of(day)
            .getDisplayName(java.time.format.TextStyle.FULL, context.resources.configuration.locales[0])

    private companion object {
        const val TIMEOUT = 10_000L
        const val PROFILE =
            """{"display_name":"Henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"""
        const val EXERCISES =
            """{"exercises":[{"id":"bench","user_id":null,"name":"bench","muscle_group":"chest","kind":"strength",""" +
                """"video_url":null,"name_de":"Bankdrücken","instructions":[],"instructions_de":[],""" +
                """"display_name":"Bankdrücken","display_instructions":[],"image_count":0,""" +
                """"created_at":"2026-01-01T00:00:00Z","muscles":[],"equipment":null,"notes":null,""" +
                """"archived_at":null,"measure":"reps"}]}"""
        const val TEMPLATE =
            """{"id":"t1","client_request_id":"app-t","title":"Beine","notes":null,"weekdays":[],""" +
                """"weights":"progressive","paused":false,"exercises":[],""" +
                """"created_at":"2026-12-09T00:00:00Z","updated_at":"2026-12-09T00:00:00Z"}"""
        const val PROGRAM =
            """{"id":"gzclp","builtin":true,"client_request_id":null,"title":"GZCLP","description":null,""" +
                """"experience":"beginner","equipment":"gym","sessions_per_week":3,"weeks":12,"deload_week":null,""" +
                """"deload_load_percent":70,"display_title":"GZCLP","display_description":"Drei Einheiten.",""" +
                """"next_program_id":null,"workouts":[],""" +
                """"created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-01T00:00:00Z"}"""
        const val LIFTS =
            """{"id":"lifts","builtin":true,"client_request_id":null,"title":"Lifts","description":null,""" +
                """"experience":"beginner","equipment":"gym","sessions_per_week":2,"weeks":8,"deload_week":null,""" +
                """"deload_load_percent":70,"display_title":"Lifts","display_description":"Zwei Einheiten.",""" +
                """"next_program_id":null,"workouts":[{"id":"w1","position":0,"title":"A","display_title":"A",""" +
                """"exercises":[{"id":"pe1","position":0,"exercise_id":"squat","exercise_name":"Squat",""" +
                """"exercise_name_de":"Kniebeuge","exercise_display_name":"Kniebeuge","sets":3,"reps":5,""" +
                """"rest_seconds":180,"duration_s":null,"distance_m":null,"level":null,"main":true,""" +
                """"progression":{"kind":"none"},"warmup_sets":[],"notes":null,"superset":null}]}],""" +
                """"created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-01T00:00:00Z"}"""
        const val ACTIVE_RUN =
            """{"error":{"code":"conflict","message":"Another run is active.",""" +
                """"details":{"reason":"active_run","id":"r0"}}}"""

        fun planJson(
            id: String,
            on: String,
            title: String,
            status: String,
        ) = """{"id":"$id","client_request_id":null,"planned_on":"$on","title":"$title","notes":null,""" +
            """"status":"$status","session_id":null,"exercises":[""" +
            """{"id":"pe-$id","exercise_id":"bench","exercise_name":"Bench press",""" +
            """"exercise_name_de":"Bankdrücken","exercise_display_name":"Bankdrücken",""" +
            """"exercise_measure":"reps","position":0,"notes":null,"superset":null,"warmup_sets":[],""" +
            """"sets":[{"id":"ps-$id","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,""" +
            """"duration_s":null,"distance_m":null,"level":null,"warmup":false}]}],""" +
            """"created_at":"2026-12-09T00:00:00Z","updated_at":"2026-12-09T00:00:00Z"}"""

        fun run() =
            """{"id":"r1","client_request_id":"app-r","program_id":"gzclp","title":"GZCLP","status":"active",""" +
                """"weekdays":[1,3],"progressive":true,"sessions_per_week":3,"weeks":12,"deload_week":null,""" +
                """"sessions_done":0,"sessions_total":36,"started_on":"2026-12-09","finished_on":null,"next":null,""" +
                """"workouts":[],"exercises":[],"summary":null,""" +
                """"created_at":"2026-12-09T00:00:00Z","updated_at":"2026-12-09T00:00:00Z"}"""
    }
}
