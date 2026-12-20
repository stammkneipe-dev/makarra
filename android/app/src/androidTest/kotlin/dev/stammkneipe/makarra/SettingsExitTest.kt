package dev.stammkneipe.makarra

import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.auth.MemoryTokenStore
import dev.stammkneipe.makarra.auth.SessionState
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.profile.profileTab
import dev.stammkneipe.makarra.ui.progress.ProgressDeps
import dev.stammkneipe.makarra.ui.progress.progressTab
import dev.stammkneipe.makarra.ui.training.ExerciseSources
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
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/**
 * Phase 7 exit for #164 and #165 (PLAN.md section 17) through the real graph: the stats render fixture JSON,
 * a wrong email keeps the session, the right one deletes and clears the token. The server is an interceptor.
 */
class SettingsExitTest {
    @get:Rule
    val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val key = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)
    private val tokens = MemoryTokenStore().also { runBlocking { it.save(key) } }
    private val deletes = mutableListOf<String>()

    private val server =
        Interceptor { chain ->
            val request = chain.request()
            val path = "${request.method} ${request.url.encodedPath}"
            val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            val (code, reply) =
                when (path) {
                    "GET /api/profile" -> 200 to PROFILE
                    "GET /api/plans" -> 200 to """{"plans":[]}"""
                    "GET /api/stats/weeks" -> 200 to WEEKS
                    "GET /api/stats/progression" -> 200 to PROGRESSION
                    "GET /api/stats/muscles" -> 200 to MUSCLES
                    "GET /api/tokens" -> 200 to TOKENS
                    "GET /api/entitlement" -> 200 to """{"tier":"none"}"""
                    "DELETE /api/account" -> {
                        deletes += body
                        if (body.contains("user@example.org")) 200 to """{"deleted":true}""" else 400 to MISMATCH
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

    private fun waitFor(label: String) = compose.waitUntil(TIMEOUT) { shown(label) }

    /** The week ring and the bars are canvases: their values are a content description, not text. */
    private fun waitForDescription(label: String) =
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
        }

    private fun show() {
        runBlocking { graph.session.restore() }
        val heute =
            kraftTab(
                graph.liveWorkout(),
                graph::today,
                ExerciseSources(graph::pickableExercises, graph::similarExercises),
                graph.planning,
                graph.stats,
            )
        val progress = progressTab(ProgressDeps(graph.stats, graph.tracking, graph.api))
        val profile = profileTab(graph.settings, graph.tracking)
        compose.setContent {
            MakarraTheme {
                val state by graph.session.state.collectAsStateWithLifecycle()
                MakarraRoot(
                    state,
                    {},
                    {},
                    shell =
                        ShellOptions(
                            catalog = graph.catalog,
                            screens = mapOf(AppDestination.Today to heute, AppDestination.Progress to progress),
                            profile = profile,
                        ),
                )
            }
        }
    }

    /** A screenshot for the PR in the managed device's additional output; not an assertion. */
    private fun shot(name: String) {
        compose.waitForIdle()
        val dir =
            InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let(::File)
                ?: context.getExternalFilesDir(null)
                ?: return
        // The ATD image renders nothing to uiAutomation screenshots; the Compose root draws itself.
        val bitmap =
            compose
                .onAllNodes(isRoot())
                .onLast()
                .captureToImage()
                .asAndroidBitmap()
        File(dir, "p7-settings-$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun scrollTo(label: String) = compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(label, substring = true))

    @Test
    fun statsRenderAndDeleteSignsOutOnlyOnTheRightEmail() {
        show()
        // The stats are the Übersicht section of the Progress tab since the navigation rework.
        waitFor(text(R.string.destination_progress))
        compose.onAllNodesWithText(text(R.string.destination_progress))[0].performClick()
        waitForDescription(context.getString(R.string.stats_week_summary, 2, 3))
        scrollTo("Bankdrücken")
        waitFor("Bankdrücken")
        shot("stats")

        compose.onNodeWithContentDescription(text(R.string.profile_open)).performClick()
        waitFor(text(R.string.profile_title))
        compose.onAllNodesWithText(text(R.string.destination_settings))[0].performClick()
        waitFor(text(R.string.settings_profile))
        shot("settings")
        scrollTo(text(R.string.settings_delete))
        shot("settings-bottom")

        // "Über & Diagnose": present after a scroll; the server host shows, the token never does.
        scrollTo(text(R.string.settings_diag_title))
        waitFor("makarra.test")
        assertFalse(shown(key))
        shot("diagnostics")

        compose.onNodeWithText(text(R.string.settings_delete)).performClick()
        compose.onNodeWithText(text(R.string.settings_delete_email)).performTextInput("wrong@example.org")
        shot("delete-dialog")
        compose.onNodeWithText(text(R.string.settings_delete_confirm)).performClick()
        waitFor("Email does not match the account.")
        assertEquals(key, runBlocking { tokens.load() })

        compose.onNodeWithText(text(R.string.settings_delete)).performClick()
        compose.onNodeWithText(text(R.string.settings_delete_email)).performTextInput("user@example.org")
        compose.onNodeWithText(text(R.string.settings_delete_confirm)).performClick()
        compose.waitUntil(TIMEOUT) { deletes.size == 2 }
        // SignedOut is set after the token and the database are cleared.
        compose.waitUntil(TIMEOUT) { graph.session.state.value is SessionState.SignedOut }
        assertEquals(listOf("""{"email":"wrong@example.org"}""", """{"email":"user@example.org"}"""), deletes)
        assertNull(runBlocking { tokens.load() })
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val PROFILE =
            """{"display_name":"Henry","height_cm":182,"weekly_strength_target":3,"latest_bodyweight":null}"""
        const val WEEKS =
            """{"target":3,"weeks":[""" +
                """{"week_start":"2026-11-30","week_end":"2026-12-06","strength_sessions":3,""" +
                """"bike_sessions":1,"met_target":true},""" +
                """{"week_start":"2026-12-07","week_end":"2026-12-13","strength_sessions":2,""" +
                """"bike_sessions":1,"swim_sessions":1,"met_target":false}]}"""
        const val PROGRESSION =
            """{"exercises":[{"exercise_id":"bench","exercise_name":"Bench press",""" +
                """"exercise_name_de":"Bankdrücken","exercise_display_name":"Bankdrücken","muscle_group":"chest",""" +
                """"last_performed_on":"2026-12-08","last_best":{"weight_kg":80,"reps":5,"duration_s":null},""" +
                """"first_best_in_window":null,"sessions_in_window":4,""" +
                """"suggestion":{"kind":"add_weight","weight_kg":82.5,"reps":5,"sets":3},"last_e1rm_kg":93.3}]}"""
        const val MUSCLES =
            """{"weeks":[],"summary":[{"muscle":"chest","current_sets":9.5,"average_sets":8,"weeks_averaged":7}]}"""
        const val TOKENS =
            """{"tokens":[{"id":"t1","name":"Coach","created_at":"2026-12-01T00:00:00Z","last_used_at":null,""" +
                """"revoked_at":null,"kind":"talos"},{"id":"t2","name":"Alt","created_at":"2025-01-01T00:00:00Z",""" +
                """"last_used_at":null,"revoked_at":null,"kind":"legacy"}]}"""
        const val MISMATCH =
            """{"error":{"code":"validation","message":"Email does not match the account."}}"""
    }
}
