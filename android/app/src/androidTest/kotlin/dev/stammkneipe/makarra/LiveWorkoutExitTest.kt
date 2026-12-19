package dev.stammkneipe.makarra

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.auth.MemoryTokenStore
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.training.TrainingNotifications
import dev.stammkneipe.makarra.training.WorkoutService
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
import okio.Buffer
import org.junit.After
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Phase 5 exit (PLAN.md section 17) on a device, through the real graph: start a free workout, complete a
 * rep set, see the rest notification posted, complete a hold with the stopwatch, and finish. The first
 * POST gets a 503 and the draft stays; the second finish sends the same `client_request_id` and gets a
 * replayed 200; only then is the draft gone. The server is an OkHttp interceptor, like [LoginPasteTest]:
 * debug cleartext is allowed for 10.0.2.2 only.
 */
class LiveWorkoutExitTest {
    @get:Rule
    val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val key = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)
    private val tokens = MemoryTokenStore().also { runBlocking { it.save(key) } }
    private val posts = mutableListOf<String>()

    private val server =
        Interceptor { chain ->
            val request = chain.request()
            val path = "${request.method} ${request.url.encodedPath}"
            val (code, body) =
                when (path) {
                    "GET /api/profile" -> 200 to PROFILE
                    "GET /api/exercises" -> 200 to EXERCISES
                    "POST /api/sessions" -> {
                        posts += Buffer().also { request.body?.writeTo(it) }.readUtf8()
                        if (posts.size == 1) 503 to UNAVAILABLE else 200 to SESSION
                    }
                    else -> 404 to """{"error":{"code":"not_found","message":"$path"}}"""
                }
            Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("")
                .apply { if (posts.size > 1 && path == "POST /api/sessions") header("X-Idempotent-Replay", "true") }
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }

    private val db = Room.inMemoryDatabaseBuilder(context, MakarraDatabase::class.java).build()
    private val graph =
        AppGraph(context, tokens, "https://makarra.test", db, OkHttpClient.Builder().addInterceptor(server).build())

    @After
    fun close() {
        WorkoutService.Control(context).stop()
        graph.close()
    }

    private fun text(id: Int) = context.getString(id)

    private fun draft() = runBlocking { graph.drafts.load() }

    private fun ongoing(): Notification? =
        context
            .getSystemService(NotificationManager::class.java)
            ?.activeNotifications
            ?.firstOrNull { it.id == TrainingNotifications.ONGOING_ID }
            ?.notification

    private fun show() {
        // The start button asks for this; grant it up front so no system dialog covers the screen.
        instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        runBlocking { graph.session.restore() }
        val kraft =
            kraftTab(
                graph.liveWorkout(),
                graph::today,
                ExerciseSources(graph::pickableExercises, graph::similarExercises),
            )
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
        val file = java.io.File(dir, "p5-$name.png")
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Every set is done: the floating bar's "Training beenden", then "Beenden" in the confirmation. */
    private fun finish() {
        compose.onNodeWithContentDescription(text(R.string.training_end_workout)).performClick()
        compose.onNodeWithText(text(R.string.training_finish)).performClick()
    }

    private fun addExercise(name: String) {
        compose.onNodeWithContentDescription(text(R.string.training_add_exercise)).performClick()
        compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(name).performClick()
        // Back on the workout: the picker's search field is gone and the exercise is in the draft.
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodesWithText(text(R.string.catalog_search)).fetchSemanticsNodes().isEmpty() &&
                draft()?.exercises?.any { it.name == name } == true
        }
    }

    @Test
    fun freeWorkoutRepRestHoldFinishWithReplay() {
        show()
        compose.onNodeWithText(text(R.string.training_start)).performClick()
        compose.waitUntil(TIMEOUT) { draft() != null }
        val requestId = assertNotNull(draft()).clientRequestId
        assertTrue(requestId.startsWith("app-"), requestId)

        // A rep set, then the rest notification with its countdown.
        addExercise("Bankdrücken")
        val set1 = context.getString(R.string.training_set_label, 1)
        compose.onNodeWithContentDescription(context.getString(R.string.training_set_toggle, set1)).performClick()
        compose.waitUntil(TIMEOUT) { ongoing()?.extras?.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) == true }
        shot("rest")
        val rest = assertNotNull(ongoing())
        assertTrue(rest.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(
            true,
            draft()
                ?.exercises
                ?.get(0)
                ?.sets
                ?.get(0)
                ?.done,
        )

        // A hold on the stopwatch.
        addExercise("Unterarmstütz")
        compose.onNodeWithText(text(R.string.training_stopwatch_start)).performClick()
        compose.waitUntil(TIMEOUT) { draft()?.stopwatch != null }
        Thread.sleep(HOLD_MILLIS)
        shot("stopwatch")
        val stop = context.getString(R.string.training_stopwatch_stop_label, set1)
        compose.onNodeWithContentDescription(stop).performClick()
        compose.waitUntil(TIMEOUT) {
            draft()
                ?.exercises
                ?.get(1)
                ?.sets
                ?.get(0)
                ?.done == true
        }
        val hold =
            assertNotNull(
                draft()
                    ?.exercises
                    ?.get(1)
                    ?.sets
                    ?.get(0)
                    ?.holdSeconds,
            )
        assertTrue(hold >= 1, "hold $hold")

        // First finish: 503, the draft and its id stay.
        finish()
        compose.waitUntil(TIMEOUT) { posts.size == 1 }
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodesWithText(text(R.string.training_finish_offline)).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(requestId, draft()?.clientRequestId)
        shot("finish-failed")

        // Second finish: the same id, a replayed 200, then the draft is gone and the service stops.
        finish()
        compose.waitUntil(TIMEOUT) { draft() == null }
        assertEquals(2, posts.size)
        posts.forEach { assertTrue(it.contains(""""client_request_id":"$requestId""""), it) }
        compose.waitUntil(TIMEOUT) { ongoing() == null }
        compose.onNodeWithText(text(R.string.training_start)).assertExists()
        assertNull(draft())
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val HOLD_MILLIS = 1_500L
        const val PROFILE =
            """{"display_name":"Henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"""
        const val UNAVAILABLE = """{"error":{"code":"internal","message":"busy"}}"""
        const val SESSION =
            """{"id":"s1","type":"strength","client_request_id":"app-x","performed_on":"2026-12-09",""" +
                """"notes":null,"created_at":"2026-12-09T18:00:00Z","updated_at":"2026-12-09T18:00:00Z",""" +
                """"exercises":[]}"""

        fun exercise(
            id: String,
            name: String,
            measure: String,
        ) = """{"id":"$id","user_id":null,"name":"$id","muscle_group":"chest","kind":"strength",""" +
            """"video_url":null,"name_de":"$name","instructions":[],"instructions_de":[],""" +
            """"display_name":"$name","display_instructions":[],"image_count":0,""" +
            """"created_at":"2026-01-01T00:00:00Z","muscles":[],"equipment":null,"notes":null,""" +
            """"archived_at":null,"measure":"$measure"}"""

        val EXERCISES =
            listOf(exercise("bench", "Bankdrücken", "reps"), exercise("plank", "Unterarmstütz", "time"))
                .joinToString(",", prefix = """{"exercises":[""", postfix = "]}")
    }
}
