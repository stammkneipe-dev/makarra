package dev.stammkneipe.makarra.maestro.live

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.room.Room
import dev.stammkneipe.makarra.AppGraph
import dev.stammkneipe.makarra.MakarraActivity
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.health.NoHealthSink
import dev.stammkneipe.makarra.maestro.shared.MemoryDraftStore
import dev.stammkneipe.makarra.maestro.shared.MemoryReminder
import dev.stammkneipe.makarra.maestro.shared.MemoryTokenStore
import dev.stammkneipe.makarra.maestro.shared.MemoryTrainingPrefs
import dev.stammkneipe.makarra.training.EffectHandler
import dev.stammkneipe.makarra.ui.home.MemoryEquipmentStore
import dev.stammkneipe.makarra.ui.tracking.TrackingImport
import okhttp3.OkHttpClient
import java.util.Locale

/**
 * Isolated live Maestro host (docs/android/maestro.md): real OkHttpMakarraApi against the local
 * Wrangler Worker on 127.0.0.1, real sign-in through the API-token paste path, in-memory local
 * storage, no Health Connect and no alarms. Production, debug and the fake maestro app stay untouched.
 */
class MaestroLiveActivity : MakarraActivity() {
    override fun attachBaseContext(newBase: Context) {
        Locale.setDefault(Locale.GERMANY)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(Locale.GERMANY)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Reset the device-local seen set on every launch (host-side clearState can miss the device's
        // current user), then keep only the seeded baseline account seen so the intro flows start
        // with their fresh accounts unseen every run.
        getSharedPreferences("onboarding", MODE_PRIVATE)
            .edit()
            .clear()
            .putBoolean("seen.$SEEDED_USER_ID", true)
            .commit()
        super.onCreate(savedInstanceState)
    }

    override fun createGraph(): AppGraph {
        val port =
            intent?.getStringExtra(EXTRA_PORT)?.toIntOrNull()?.takeIf { it in 1..65535 }
                ?: intent?.getIntExtra(EXTRA_PORT, DEFAULT_PORT)?.takeIf { it in 1..65535 }
                ?: DEFAULT_PORT
        val db = Room.inMemoryDatabaseBuilder(applicationContext, MakarraDatabase::class.java).build()
        return AppGraph(
            context = applicationContext,
            tokenStore = MemoryTokenStore(token = null),
            baseUrl = "http://127.0.0.1:$port",
            db = db,
            http = OkHttpClient.Builder().build(),
            draftsOverride = MemoryDraftStore(),
            prefsOverride = MemoryTrainingPrefs(),
            reminderOverride = MemoryReminder(),
            equipmentOverride = MemoryEquipmentStore(),
            effectsOverride = EffectHandler.None,
            healthOverride = NoHealthSink,
            healthAccessOverride = { HealthAccess.Unavailable },
            healthImportOverride = TrackingImport.None,
        )
    }

    companion object {
        private const val SEEDED_USER_ID = "maestro-live-user"
        private const val DEFAULT_PORT = 8787
        const val EXTRA_PORT = "port"
    }
}
