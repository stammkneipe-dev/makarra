package dev.stammkneipe.makarra

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.auth.MemoryTokenStore
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.health.HealthPermissions
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.WorkoutCommand
import dev.stammkneipe.makarra.ui.tracking.TrackerPage
import dev.stammkneipe.makarra.ui.tracking.WeightOutcome
import dev.stammkneipe.makarra.ui.tracking.WeightViewModel
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.reflect.KClass
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Phase 8 on a device with Health Connect (#166, #167): the real graph, the real Health Connect, and an
 * interceptor as the server. Skipped where Health Connect is missing, such as the AOSP ATD managed device.
 * Permissions are granted with `pm grant` from the instrumentation shell, not through the sheet.
 */
class HealthConnectDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val calls = mutableListOf<String>()
    private val clientIds = mutableListOf<String>()

    private val server =
        Interceptor { chain ->
            val request = chain.request()
            val path = "${request.method} ${request.url.encodedPath}"
            calls += path
            val (code, reply) =
                when (path) {
                    "GET /api/profile" -> 200 to PROFILE
                    "POST /api/sessions" -> 201 to SESSION
                    "POST /api/bodyweight" -> 201 to WEIGH_IN
                    "GET /api/sessions" -> 200 to """{"sessions":[]}"""
                    "GET /api/bodyweight" -> 200 to """{"entries":[]}"""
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
    private val key = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)
    private val tokens = MemoryTokenStore().also { runBlocking { it.save(key) } }
    private val graph by lazy {
        AppGraph(context, tokens, "https://makarra.test", db, OkHttpClient.Builder().addInterceptor(server).build())
    }

    @Before
    fun grant() {
        assumeTrue(HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE)
        HealthPermissions.all.forEach { permission ->
            instrumentation.uiAutomation.executeShellCommand("pm grant ${context.packageName} $permission").close()
        }
    }

    @After
    fun clean() {
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) return
        val client = HealthConnectClient.getOrCreate(context)
        runBlocking {
            listOf(ExerciseSessionRecord::class, WeightRecord::class).forEach { type ->
                client.deleteRecords(type, emptyList(), clientIds)
            }
        }
        graph.close()
    }

    private fun <T : Record> mine(type: KClass<T>): List<T> =
        runBlocking {
            val now = Instant.now()
            val range = TimeRangeFilter.between(now.minus(2, ChronoUnit.DAYS), now.plus(1, ChronoUnit.DAYS))
            HealthConnectClient
                .getOrCreate(context)
                .readRecords(ReadRecordsRequest(type, range))
                .records
                .filter { it.metadata.clientRecordId in clientIds }
        }

    @Test
    fun finishWritesOneSessionAndAWeighInWritesOneWeightAndTheImportSkipsBoth() {
        runBlocking {
            assertEquals(HealthRecorder.Phone, graph.trainingPrefs.recorder())

            val requestId = "app-device-${System.nanoTime()}"
            clientIds += requestId
            val start = Instant.now().minus(40, ChronoUnit.MINUTES)
            val free = graph.reducer.free(graph.today(), requestId, "Gerätetest", start)
            val added = graph.reducer.addExercise(free, BENCH)
            val ex = added.exercises[0]
            val done = graph.reducer.reduce(added, WorkoutCommand.ToggleSet(ex.id, ex.sets[0].id), start).draft
            graph.drafts.save(done.copy(recorder = graph.trainingPrefs.recorder()))
            graph.finisher.finish()

            val sessions = mine(ExerciseSessionRecord::class)
            assertEquals(1, sessions.size)
            assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, sessions[0].exerciseType)
            assertEquals("Gerätetest", sessions[0].title)

            clientIds += WEIGH_IN_ID
            val saved = WeightViewModel(graph.tracking).save(NewBodyweight(graph.today(), 81.3, null))
            assertEquals(WeightOutcome.Saved, saved)
            val weights = mine(WeightRecord::class)
            assertEquals(1, weights.size)
            assertEquals(81.3, weights[0].weight.inKilograms, 1e-6)

            // Our own records come back from Health Connect and are not posted again.
            calls.clear()
            graph.healthImport.run(TrackerPage.Weight)
            graph.healthImport.run(TrackerPage.Bike)
            assertTrue(calls.none { it == "POST /api/bodyweight" || it == "POST /api/sessions" }, calls.toString())
        }
    }

    private companion object {
        const val WEIGH_IN_ID = "w-device"
        const val PROFILE =
            """{"display_name":"Henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"""
        const val SESSION =
            """{"id":"s1","type":"strength","client_request_id":"app-x","performed_on":"2026-12-09",""" +
                """"notes":null,"created_at":"2026-12-09T18:00:00Z","updated_at":"2026-12-09T18:00:00Z",""" +
                """"exercises":[]}"""
        val WEIGH_IN =
            """{"id":"$WEIGH_IN_ID","measured_on":"2026-12-09","weight_kg":81.3,"notes":null,""" +
                """"created_at":"2026-12-09T08:00:00Z"}"""
        val BENCH =
            Exercise(
                id = "bench",
                userId = null,
                name = "bench",
                muscleGroup = "chest",
                kind = ExerciseKind.Strength,
                videoUrl = null,
                nameDe = null,
                instructions = emptyList(),
                instructionsDe = emptyList(),
                displayName = "Bankdrücken",
                displayInstructions = emptyList(),
                imageCount = 0,
                createdAt = "2026-01-01T00:00:00Z",
                muscles = emptyList(),
                equipment = null,
                notes = null,
                archivedAt = null,
                measure = ExerciseMeasure.Reps,
            )
    }
}
