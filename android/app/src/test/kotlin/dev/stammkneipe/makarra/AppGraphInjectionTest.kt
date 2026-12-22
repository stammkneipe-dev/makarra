package dev.stammkneipe.makarra

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.auth.SessionState
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.HealthSink
import dev.stammkneipe.makarra.model.HeartSample
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.TokenStore
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.network.AppApi
import dev.stammkneipe.makarra.training.EffectHandler
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.ui.home.MemoryEquipmentStore
import dev.stammkneipe.makarra.ui.settings.WeeklyReminder
import dev.stammkneipe.makarra.ui.tracking.TrackingImport
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Proxy
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

/** The graph seams the Maestro harness injects stay testable without touching platform stores. */
@RunWith(RobolectricTestRunner::class)
class AppGraphInjectionTest {
    private val profile = Profile("Henry", 181, 3, null)

    private class MemoryTokens : TokenStore {
        private var token: String? = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)

        override suspend fun load(): String? = token

        override suspend fun save(token: String) {
            this.token = token
        }

        override suspend fun clear() {
            token = null
        }
    }

    private class Prefs : TrainingPrefs {
        override suspend fun suggestWarmups() = TrainingPrefs.SUGGEST_WARMUPS_DEFAULT

        override suspend fun setSuggestWarmups(on: Boolean) = Unit

        override suspend fun keepScreenOn() = TrainingPrefs.KEEP_SCREEN_ON_DEFAULT

        override suspend fun setKeepScreenOn(on: Boolean) = Unit
    }

    private class Reminder : WeeklyReminder {
        override suspend fun enabled() = false

        override suspend fun setEnabled(on: Boolean) = Unit

        override suspend fun rememberTarget(target: Int) = Unit

        override suspend fun rememberWeeks(weeks: WeeksResponse) = Unit
    }

    private class Sink : HealthSink {
        override suspend fun writeStrength(
            clientRequestId: String,
            start: Instant,
            end: Instant,
            title: String,
            heartRate: List<HeartSample>,
        ) = Unit

        override suspend fun writeBike(
            clientRequestId: String,
            start: Instant,
            end: Instant,
            distanceKm: Double?,
            kcal: Int?,
        ) = Unit

        override suspend fun writeSwim(
            clientRequestId: String,
            start: Instant,
            end: Instant,
            distanceM: Int?,
            poolLengthM: Int?,
            kcal: Int?,
        ) = Unit

        override suspend fun writeWeight(
            clientRequestId: String,
            measuredOn: CalendarDate,
            weightKg: Double,
        ) = Unit
    }

    private val noApi: AppApi =
        // SAFETY: the proxy is created for exactly AppApi, so the cast cannot fail.
        Proxy.newProxyInstance(AppApi::class.java.classLoader, arrayOf(AppApi::class.java)) { proxy, method, _ ->
            when (method.name) {
                "toString" -> "NoApi"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> false
                else -> error("unexpected call ${method.name}")
            }
        } as AppApi

    @Test
    fun injectedPortsAndStoresReplaceTheProductionOnes() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            val db = Room.inMemoryDatabaseBuilder(context, MakarraDatabase::class.java).build()
            val api =
                object : AppApi by noApi {
                    override suspend fun profile(): Profile = profile
                }
            val drafts =
                object : DraftStore {
                    override suspend fun load(): WorkoutDraft? = null

                    override suspend fun save(draft: WorkoutDraft?) = Unit
                }
            val prefs = Prefs()
            val reminder = Reminder()
            val equipment = MemoryEquipmentStore()
            val effects = EffectHandler { _, _ -> Unit }
            val sink = Sink()
            val graph =
                AppGraph(
                    context = context,
                    tokenStore = MemoryTokens(),
                    baseUrl = "https://maestro.invalid",
                    db = db,
                    http = OkHttpClient(),
                    apiOverride = api,
                    draftsOverride = drafts,
                    clockOverride = { Instant.parse("2026-12-08T18:00:00Z") },
                    prefsOverride = prefs,
                    reminderOverride = reminder,
                    equipmentOverride = equipment,
                    effectsOverride = effects,
                    healthOverride = sink,
                    healthAccessOverride = { HealthAccess.Unavailable },
                    healthImportOverride = TrackingImport.None,
                )
            try {
                assertSame(api, graph.api)
                assertSame(drafts, graph.drafts)
                assertEquals(Instant.parse("2026-12-08T18:00:00Z"), graph.clock())
                assertSame(prefs, graph.trainingPrefs)
                assertSame(reminder, graph.reminder)
                assertSame(equipment, graph.equipment)
                assertSame(effects, graph.workoutEffects)
                assertSame(sink, graph.health)
                assertEquals(HealthAccess.Unavailable, graph.healthAccess())
                assertSame(TrackingImport.None, graph.healthImport)
                graph.session.restore()
                val signedIn = assertIs<SessionState.SignedIn>(graph.session.state.value)
                assertEquals(profile, signedIn.profile)
            } finally {
                graph.close()
            }
        }
}
