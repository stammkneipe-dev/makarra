package dev.stammkneipe.makarra.ui.settings

import androidx.lifecycle.ViewModel
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ApiTokenInfo
import dev.stammkneipe.makarra.model.CodeRedemption
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.ProfilePatch
import dev.stammkneipe.makarra.model.StravaConnection
import dev.stammkneipe.makarra.model.Tier
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.signedIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerializationException
import java.net.URI
import java.net.URISyntaxException

/** The mirrored profile (PLAN.md section 7): [refresh] reads the server, [profile] the last stored answer. */
interface ProfileMirror {
    suspend fun refresh()

    suspend fun profile(): Profile?
}

/** Device-only settings: the warm-up switch (#214), the keep-screen-on switch (#373) and the Sunday reminder. */
class SettingsLocal(
    val prefs: TrainingPrefs,
    val reminder: WeeklyReminder,
)

/** One settings screen. [failure] is the last failed action; a 400 or 409 message is the server's. */
data class SettingsState(
    val profile: Load<Profile> = Load.Loading,
    val tokens: Load<List<ApiTokenInfo>> = Load.Loading,
    val tier: Tier? = null,
    val suggestWarmups: Boolean = TrainingPrefs.SUGGEST_WARMUPS_DEFAULT,
    /** #373: keep the screen on during a live workout; device only, off by default. */
    val keepScreenOn: Boolean = TrainingPrefs.KEEP_SCREEN_ON_DEFAULT,
    val reminder: Boolean = false,
    val profileSaved: Boolean = false,
    val redeemed: CodeRedemption? = null,
    val failure: ApiFailure? = null,
    /** "Über & Diagnose" (#diagnostics); null until the provider answered or in previews and tests. */
    val diagnostics: DiagnosticsSnapshot? = null,
    /** The Strava connection; null while the feature is off, unreachable, or not loaded yet. */
    val strava: StravaConnection? = null,
)

/**
 * #165. [onSignedOut] is the one sign-out (token, draft, mirror, outbox); it also runs on a 401. The
 * issue's `TokenStore` parameter is not taken: [onSignedOut] already clears the token.
 */
@Suppress("TooManyFunctions") // One method per settings action; the screen binds each.
class SettingsViewModel(
    private val api: MakarraApi,
    private val onSignedOut: suspend () -> Unit,
    private val profiles: ProfileMirror,
    private val local: SettingsLocal,
    /** The "Über & Diagnose" snapshot, read on every [load]; null keeps the section hidden. */
    private val diagnostics: suspend () -> DiagnosticsSnapshot? = { null },
) : ViewModel() {
    private val mutableState = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = mutableState.asStateFlow()

    suspend fun load() {
        val refreshed = signedIn(onSignedOut) { profiles.refresh() }
        val profile = profiles.profile()
        profile?.let { local.reminder.rememberTarget(it.weeklyStrengthTarget) }
        val tokens = signedIn(onSignedOut) { api.tokens() }
        val tier = tier(api, onSignedOut)
        // A missing Strava client, old server, or failed read hides the row; it never blocks settings.
        val strava = stravaOrNull()
        // A failed diagnostics read hides its section; the rest of the screen still loads.
        val diagnostics =
            try {
                diagnostics()
            } catch (failure: CancellationException) {
                throw failure
            } catch (ignored: Exception) {
                null
            }
        mutableState.update {
            it.copy(
                diagnostics = diagnostics,
                profile =
                    when {
                        profile != null -> Load.Ready(profile)
                        refreshed is Call.Err -> Load.Failed(refreshed.failure)
                        else -> Load.Loading
                    },
                tokens = tokens.active(),
                tier = tier,
                strava = strava,
                suggestWarmups = local.prefs.suggestWarmups(),
                keepScreenOn = local.prefs.keepScreenOn(),
                reminder = local.reminder.enabled(),
            )
        }
    }

    /** Sends only the fields that differ; a target outside 1…14 or an empty patch sends nothing. */
    suspend fun saveProfile(patch: ProfilePatch) {
        val target = patch.weeklyStrengthTarget
        val bar = patch.barWeightKg
        val invalid =
            (target != null && target !in WeeklyTarget.RANGE) ||
                (bar != null && (bar !in PlateBarWeight.RANGE || !PlateBarWeight.isStep(bar)))
        if (invalid || patch == ProfilePatch()) return
        when (val saved = signedIn(onSignedOut) { api.updateProfile(patch) }) {
            is Call.Ok -> {
                local.reminder.rememberTarget(saved.value.weeklyStrengthTarget)
                signedIn(onSignedOut) { profiles.refresh() }
                mutableState.update { it.copy(profile = Load.Ready(saved.value), profileSaved = true, failure = null) }
            }
            is Call.Err -> fail(saved.failure)
        }
    }

    @Suppress("SwallowedException") // An unreachable or old server just hides the Strava row.
    private suspend fun stravaOrNull(): StravaConnection? =
        try {
            api.stravaConnection()
        } catch (unauthorized: ApiFailure.Unauthorized) {
            onSignedOut()
            null
        } catch (unavailable: ApiFailure) {
            null
        }

    /** Disconnects and reloads the row; the server revokes the Strava grant first. */
    suspend fun disconnectStrava() {
        when (val ended = signedIn(onSignedOut) { api.disconnectStrava() }) {
            is Call.Ok -> {
                val strava =
                    try {
                        api.stravaConnection()
                    } catch (failure: ApiFailure) {
                        fail(failure)
                        null
                    }
                mutableState.update { it.copy(strava = strava) }
            }
            is Call.Err -> fail(ended.failure)
        }
    }

    suspend fun revoke(id: String) {
        when (val revoked = signedIn(onSignedOut) { api.revokeToken(id) }) {
            is Call.Ok -> mutableState.update { it.copy(tokens = signedIn(onSignedOut) { api.tokens() }.active()) }
            is Call.Err -> fail(revoked.failure)
        }
    }

    /** The JSON export as the server sent it; the screen shares it and uploads nothing. Null on failure. */
    suspend fun export(): String? =
        when (val json = signedIn(onSignedOut) { api.exportJson() }) {
            is Call.Ok -> json.value
            is Call.Err -> {
                fail(json.failure)
                null
            }
        }

    /** Sends the typed email. Only a success signs out; a wrong email is the server's message. */
    suspend fun deleteAccount(email: String) {
        when (val deleted = signedIn(onSignedOut) { api.deleteAccount(email.trim()) }) {
            is Call.Ok -> onSignedOut()
            is Call.Err -> fail(deleted.failure)
        }
    }

    /** What the code unlocked, or null with [SettingsState.failure] set. */
    suspend fun redeem(code: String): CodeRedemption? {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return null
        return when (val redeemed = signedIn(onSignedOut) { api.redeemCode(trimmed) }) {
            is Call.Ok -> {
                mutableState.update { it.copy(redeemed = redeemed.value, failure = null) }
                redeemed.value
            }
            is Call.Err -> {
                fail(redeemed.failure)
                null
            }
        }
    }

    suspend fun setSuggestWarmups(on: Boolean) {
        local.prefs.setSuggestWarmups(on)
        mutableState.update { it.copy(suggestWarmups = on) }
    }

    /** #373: the device-only keep-screen-on switch; nothing is sent to the server. */
    suspend fun setKeepScreenOn(on: Boolean) {
        local.prefs.setKeepScreenOn(on)
        mutableState.update { it.copy(keepScreenOn = on) }
    }

    suspend fun setReminder(on: Boolean) {
        local.reminder.setEnabled(on)
        mutableState.update { it.copy(reminder = on) }
    }

    /** "Abmelden": no server call, like iOS; the session state change leaves the signed-in shell. */
    suspend fun signOut() = onSignedOut()

    fun dismiss() = mutableState.update { it.copy(failure = null, redeemed = null, profileSaved = false) }

    private fun fail(failure: ApiFailure) = mutableState.update { it.copy(failure = failure, profileSaved = false) }
}

/** `GET /api/entitlement` only; the Gold pack is not downloaded (#165). Unknown is null. */
private suspend fun tier(
    api: MakarraApi,
    onSignedOut: suspend () -> Unit,
): Tier? =
    try {
        when (val entitlement = signedIn(onSignedOut) { api.entitlement() }) {
            is Call.Ok -> entitlement.value.tier
            is Call.Err -> null
        }
    } catch (ignored: SerializationException) {
        // A paid tier without its proof fields: the tier is not shown rather than guessed.
        null
    }

private fun Call<List<ApiTokenInfo>>.active(): Load<List<ApiTokenInfo>> =
    when (this) {
        is Call.Ok -> Load.Ready(value.filter { it.revokedAt == null })
        is Call.Err -> Load.Failed(failure)
    }

/** The weekly strength target the API accepts (OpenAPI `Profile.weekly_strength_target`). */
object WeeklyTarget {
    private const val MIN = 1
    private const val MAX = 14
    val RANGE = MIN..MAX

    /** The stepper: one step from [current], never outside [RANGE]. */
    fun step(
        current: Int,
        delta: Int,
    ): Int = (current + delta).coerceIn(RANGE)
}

/** The bar weight the API accepts (ADR-029): 0–50 kg in 0.5 steps, default 20. */
object PlateBarWeight {
    const val MAX_KG = 50.0
    const val STEP = 0.5
    const val STEP_EPSILON = 1e-9

    val RANGE = 0.0..MAX_KG

    fun isStep(value: Double): Boolean = kotlin.math.abs(value * 2 - Math.round(value * 2)) < STEP_EPSILON

    /** The stepper: one 0.5 step from [current], clamped to [RANGE]. */
    fun step(
        current: Double,
        delta: Int,
    ): Double = (current + delta * STEP).coerceIn(RANGE)
}

/** Only the fields that differ from [original]. Height text that is not a number leaves height out. */
fun profilePatch(
    original: Profile,
    displayName: String,
    heightText: String,
    target: Int,
): ProfilePatch {
    val name = displayName.trim().takeIf { it.isNotEmpty() && it != original.displayName }
    val height = heightText.trim().toIntOrNull()?.takeIf { it != original.heightCm }
    val weekly = target.takeIf { it != original.weeklyStrengthTarget }
    return ProfilePatch(displayName = name, heightCm = height, weeklyStrengthTarget = weekly)
}

/** A redeemed link opens only when it is `https` with a host (#165); a program opens nothing. */
fun linkToOpen(redemption: CodeRedemption): String? =
    when (redemption) {
        is CodeRedemption.Program -> null
        is CodeRedemption.Link ->
            try {
                val uri = URI(redemption.url)
                redemption.url.takeIf { uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty() }
            } catch (ignored: URISyntaxException) {
                // Not a URL at all: nothing to open.
                null
            }
    }
