package dev.stammkneipe.makarra.training

import android.content.Context
import dev.stammkneipe.makarra.model.HealthRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Training settings that live on this device only. `suggestWarmups` is the iOS `WarmupPreference`: when on,
 * an added exercise gets the warm-up ramp (issue #158). Off by default (ADR-009). `keepScreenOn` is #373:
 * the screen stays on during a live workout only when the user opted in, and never leaves the device.
 */
interface TrainingPrefs {
    suspend fun suggestWarmups(): Boolean

    suspend fun setSuggestWarmups(on: Boolean)

    /** #373: whether a running workout may keep the screen on; off unless the user opted in. */
    suspend fun keepScreenOn(): Boolean

    suspend fun setKeepScreenOn(on: Boolean)

    /**
     * #166: who records a workout started now on this device. [HealthRecorder.Off] unless Health Connect may
     * store exercise sessions; then the phone. The watch path is phase 9.
     */
    suspend fun recorder(): HealthRecorder = HealthRecorder.Off

    companion object {
        const val SUGGEST_WARMUPS_DEFAULT = false

        /** #373: explicit opt-in, so a running workout does not keep the screen on unasked. */
        const val KEEP_SCREEN_ON_DEFAULT = false

        /** Always the defaults; nothing is stored. */
        val Defaults: TrainingPrefs =
            object : TrainingPrefs {
                override suspend fun suggestWarmups() = SUGGEST_WARMUPS_DEFAULT

                override suspend fun setSuggestWarmups(on: Boolean) = Unit

                override suspend fun keepScreenOn() = KEEP_SCREEN_ON_DEFAULT

                override suspend fun setKeepScreenOn(on: Boolean) = Unit
            }
    }
}

/**
 * [TrainingPrefs] in a private `SharedPreferences` file. No DataStore yet: one boolean does not need it,
 * and the file is outside the Room database, so sign-out keeps it like iOS keeps `@AppStorage`.
 */
class SharedTrainingPrefs(
    context: Context,
    private val recorder: suspend () -> HealthRecorder = { HealthRecorder.Off },
) : TrainingPrefs {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override suspend fun suggestWarmups(): Boolean =
        withContext(Dispatchers.IO) { prefs.getBoolean(SUGGEST_WARMUPS, TrainingPrefs.SUGGEST_WARMUPS_DEFAULT) }

    override suspend fun setSuggestWarmups(on: Boolean) =
        withContext(Dispatchers.IO) { prefs.edit().putBoolean(SUGGEST_WARMUPS, on).apply() }

    override suspend fun keepScreenOn(): Boolean =
        withContext(Dispatchers.IO) { prefs.getBoolean(KEEP_SCREEN_ON, TrainingPrefs.KEEP_SCREEN_ON_DEFAULT) }

    override suspend fun setKeepScreenOn(on: Boolean) =
        withContext(Dispatchers.IO) {
            prefs.edit().putBoolean(KEEP_SCREEN_ON, on).apply()
        }

    override suspend fun recorder(): HealthRecorder = recorder.invoke()

    private companion object {
        const val FILE = "training"
        const val SUGGEST_WARMUPS = "suggestWarmups"
        const val KEEP_SCREEN_ON = "keepScreenOn"
    }
}
