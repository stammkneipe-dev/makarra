package dev.stammkneipe.makarra.maestro

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.HealthSink
import dev.stammkneipe.makarra.model.HeartSample
import dev.stammkneipe.makarra.model.TokenStore
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.ui.settings.WeeklyReminder
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.time.Instant

/** The fixture's fake key; accepted by TokenShape and never leaves the process. */
val MAESTRO_TOKEN = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)

class MemoryTokenStore(
    private var token: String? = MAESTRO_TOKEN,
) : TokenStore {
    override suspend fun load(): String? = token

    override suspend fun save(token: String) {
        this.token = token
    }

    override suspend fun clear() {
        token = null
    }
}

/** In-memory draft store pre-seeded from the scene; no Room draft row or production file is written. */
class MemoryDraftStore(
    initial: dev.stammkneipe.makarra.model.WorkoutDraft? = null,
) : dev.stammkneipe.makarra.model.DraftStore {
    private var draft: dev.stammkneipe.makarra.model.WorkoutDraft? = initial

    override suspend fun load(): dev.stammkneipe.makarra.model.WorkoutDraft? = draft

    override suspend fun save(draft: dev.stammkneipe.makarra.model.WorkoutDraft?) {
        this.draft = draft
    }
}

/** In-memory TrainingPrefs so Settings switches persist within a flow but never in SharedPreferences. */
class MemoryTrainingPrefs : TrainingPrefs {
    private var warmups: Boolean = TrainingPrefs.SUGGEST_WARMUPS_DEFAULT
    private var keepOn: Boolean = TrainingPrefs.KEEP_SCREEN_ON_DEFAULT

    override suspend fun suggestWarmups(): Boolean = warmups

    override suspend fun setSuggestWarmups(on: Boolean) {
        warmups = on
    }

    override suspend fun keepScreenOn(): Boolean = keepOn

    override suspend fun setKeepScreenOn(on: Boolean) {
        keepOn = on
    }
}

/** In-memory Sunday reminder; no AlarmManager or notification permission is touched. */
class MemoryReminder : WeeklyReminder {
    private var on = false
    private var target: Int? = null

    override suspend fun enabled(): Boolean = on

    override suspend fun setEnabled(on: Boolean) {
        this.on = on
    }

    override suspend fun rememberTarget(target: Int) {
        this.target = target
    }

    override suspend fun rememberWeeks(weeks: WeeksResponse) = Unit
}

/** Belt and braces beside the removed INTERNET permission: no OkHttp call can open a socket. */
object DenyNetworkInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response = throw IOException("maestro: network is disabled")
}

/** No-op Health Connect sink; the harness never writes health records. */
object NoHealthSink : HealthSink {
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
