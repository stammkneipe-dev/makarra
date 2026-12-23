package dev.stammkneipe.makarra.maestro

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.room.Room
import dev.stammkneipe.makarra.AppGraph
import dev.stammkneipe.makarra.MakarraActivity
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.health.NoHealthSink
import dev.stammkneipe.makarra.maestro.shared.MemoryReminder
import dev.stammkneipe.makarra.maestro.shared.MemoryTokenStore
import dev.stammkneipe.makarra.maestro.shared.MemoryTrainingPrefs
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.training.EffectHandler
import dev.stammkneipe.makarra.ui.home.MemoryEquipmentStore
import dev.stammkneipe.makarra.ui.tracking.TrackingImport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.time.Instant
import java.util.Locale

/**
 * Isolated local Maestro host (docs/android/maestro.md). Subclasses the production activity only to
 * swap [createGraph] for the in-memory scene fixture; the real shell, navigation, tabs, settings and
 * screens stay in charge. Launch with the intent extra scene (Maestro launch argument) selecting
 * assets/<scene>/scene.json; no scene means the deterministic baseline.
 */
class MaestroActivity : MakarraActivity() {
    override fun attachBaseContext(newBase: Context) {
        Locale.setDefault(Locale.GERMANY)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(Locale.GERMANY)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val scene = intent?.getStringExtra(EXTRA_SCENE) ?: intent?.getStringExtra(EXTRA_SCENE_LEGACY)
        // Every scene keeps the fake account seen, so first-run onboarding never covers it — except
        // a scene that declares `freshAccount`, which clears the flag outright (clearState alone may
        // not reset it) so the intro shows as on a brand-new account.
        val seen = getSharedPreferences("onboarding", MODE_PRIVATE).edit()
        if (MaestroScenes.isFreshAccount(applicationContext, scene)) {
            seen.remove(SEEN_KEY).commit()
        } else {
            seen.putBoolean(SEEN_KEY, true).commit()
        }
        super.onCreate(savedInstanceState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        MaestroConnectivity.handle(intent)
    }

    override fun createGraph(): AppGraph {
        val scene = intent?.getStringExtra(EXTRA_SCENE) ?: intent?.getStringExtra(EXTRA_SCENE_LEGACY)
        val fixture = MaestroScenes.load(applicationContext, scene)
        val db = Room.inMemoryDatabaseBuilder(applicationContext, MakarraDatabase::class.java).build()
        val api = MaestroApi(fixture)
        val graph =
            AppGraph(
                context = applicationContext,
                tokenStore = MemoryTokenStore(MAESTRO_TOKEN),
                baseUrl = "https://maestro.invalid",
                db = db,
                http = OkHttpClient.Builder().addInterceptor(DenyNetworkInterceptor).build(),
                apiOverride = api,
                draftsOverride =
                    MaestroPersistentDraftStore(
                        applicationContext,
                        fixture.draft,
                        reset = !scene.isNullOrBlank(),
                    ),
                clockOverride = { FIXED_INSTANT },
                prefsOverride = MemoryTrainingPrefs(),
                reminderOverride = MemoryReminder(),
                equipmentOverride = MemoryEquipmentStore(fixture.equipment),
                effectsOverride = EffectHandler.None,
                healthOverride = NoHealthSink,
                healthAccessOverride = { HealthAccess.Unavailable },
                healthImportOverride = TrackingImport.None,
            )
        MaestroConnectivity.bind(fixture, graph)
        // Seed the in-memory mirror off the main thread; offline scenes use the API seed allowance
        // only for this prefill, then fail every live call with ApiFailure.Network.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            api.seed {
                runCatching { graph.mirror.refreshProfile() }
                runCatching { graph.mirror.refreshSessions() }
                runCatching { graph.mirror.refreshExercises() }
                runCatching { graph.mirror.refreshBodyweight() }
                runCatching { graph.mirror.refreshTemplates() }
                runCatching {
                    graph.mirror.refreshPlans(
                        CalendarDate("2026-12-07"),
                        CalendarDate("2026-12-13"),
                    )
                }
            }
        }
        return graph
    }

    companion object {
        private val FIXED_INSTANT: Instant = Instant.parse("2026-12-08T18:00:00Z")

        const val EXTRA_SCENE = "scene"
        const val EXTRA_SCENE_LEGACY = "dev.stammkneipe.makarra.maestro.SCENE"
        const val SEEN_KEY = "seen.maestro"
    }
}
