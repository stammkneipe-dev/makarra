package dev.stammkneipe.makarra.ui.onboarding

import android.content.Context
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Which accounts saw the onboarding on this device. Kept on sign-out, like `TrainingPrefs`. */
interface OnboardingSeenStore {
    suspend fun seen(account: String): Boolean

    suspend fun markSeen(account: String)
}

/** [OnboardingSeenStore] in a private `SharedPreferences` file, one boolean per account id. */
class SharedOnboardingSeenStore(
    context: Context,
) : OnboardingSeenStore {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override suspend fun seen(account: String): Boolean =
        withContext(Dispatchers.IO) {
            prefs.getBoolean(key(account), false)
        }

    override suspend fun markSeen(account: String) =
        withContext(Dispatchers.IO) {
            prefs.edit().putBoolean(key(account), true).apply()
        }

    private fun key(account: String) = "seen.$account"

    private companion object {
        const val FILE = "onboarding"
    }
}

/**
 * Decides after sign-in whether the onboarding opens. The server is asked first: one session or a
 * program run means the account is in use and nothing else is read. Only a fresh account reads its user
 * id from `GET /api/export` (tiny for an empty account; the profile has no id) and checks [store].
 */
class OnboardingGate(
    private val api: MakarraApi,
    private val store: OnboardingSeenStore,
) {
    /** The account id to show the onboarding for, or null. */
    suspend fun accountToGreet(): String? {
        val history = history()
        // Only a fresh account costs the export read.
        val account = if (history == AccountHistory.Fresh) accountId() else null
        return account?.takeIf { shouldShowOnboarding(store.seen(it), history) }
    }

    suspend fun markSeen(account: String) = store.markSeen(account)

    private suspend fun history(): AccountHistory =
        guarded(AccountHistory.Unknown) {
            val used =
                api.sessions(null, includeSwim = true, limit = 1, before = null).isNotEmpty() ||
                    api.currentProgramRun() != null
            if (used) AccountHistory.Used else AccountHistory.Fresh
        }

    private suspend fun accountId(): String? =
        guarded(null) {
            // OpenAPI `Export.user.id`; a different shape throws IllegalArgumentException, caught below.
            Json
                .parseToJsonElement(api.exportJson())
                .jsonObject["user"]
                ?.jsonObject
                ?.get("id")
                ?.jsonPrimitive
                ?.content
        }

    private suspend fun <T> guarded(
        fallback: T,
        block: suspend () -> T,
    ): T =
        try {
            block()
        } catch (failure: CancellationException) {
            throw failure
        } catch (ignored: ApiFailure) {
            // Offline or refused: not greeted now; the next sign-in or launch asks again.
            fallback
        } catch (ignored: SerializationException) {
            fallback
        } catch (ignored: IllegalArgumentException) {
            // A JSON shape other than the contract's.
            fallback
        }
}
