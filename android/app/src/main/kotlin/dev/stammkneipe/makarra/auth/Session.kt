package dev.stammkneipe.makarra.auth

import androidx.annotation.StringRes
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.TokenStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.security.GeneralSecurityException

/** Where the app is with the account. One value; the root screen switches on it. Mirrors iOS `LoginState`. */
sealed interface SessionState {
    /** A token is stored and the launch check is running. The root shows neither login nor shell yet. */
    data object Restoring : SessionState

    /** No token. [error] is why the last attempt failed, or null. */
    data class SignedOut(
        val error: LoginError?,
    ) : SessionState

    /** A paste or a handoff is being checked against the server. */
    data object SigningIn : SessionState

    data class SignedIn(
        val profile: Profile,
    ) : SessionState

    /** A token is stored but the server was unreachable at launch. The app opens, so a draft stays reachable. */
    data object Offline : SessionState
}

/** Why a sign-in failed, as the German message the login screen shows (#153). */
enum class LoginError(
    @param:StringRes val message: Int,
) {
    /** The pasted text is not a token, or the server refused it. */
    InvalidToken(R.string.login_error_token),

    /** The handoff code was used, expired, or unknown. */
    CodeRejected(R.string.login_error_code),
    Unreachable(R.string.login_error_network),
    NoBrowser(R.string.login_error_browser),

    /** The token could not be written to the device. */
    Storage(R.string.login_error_storage),
}

/**
 * The one sign-out (PLAN.md section 10): the token, then the draft, the mirror, and the outbox. It does not
 * revoke the token on the server. [wipeLocal] clears the database; the token is not in it.
 */
class SignOut(
    private val tokens: TokenStore,
    private val wipeLocal: suspend () -> Unit,
) {
    suspend operator fun invoke() {
        tokens.clear()
        wipeLocal()
    }
}

/** `Build.MODEL` trimmed to the 80 characters the exchange takes; never empty (#153 step 3). */
fun deviceName(model: String?): String = model?.trim()?.take(DEVICE_NAME_MAX)?.takeIf { it.isNotEmpty() } ?: "Android"

private const val DEVICE_NAME_MAX = 80

/**
 * Sign-in, launch check, and sign-out (#153, ADR-023). [api] reads the stored token; [apiWith] makes a client
 * for a token that is only checked, so nothing is saved before `GET /api/profile` answers.
 *
 * Every signed-in call goes through [authorized], so a 401 from anywhere funnels into [signOut]. Neither the
 * token nor the code is logged.
 */
class Session(
    private val tokens: TokenStore,
    private val api: MakarraApi,
    private val apiWith: (token: String) -> MakarraApi,
    private val signOutAll: SignOut,
    private val deviceName: String,
) {
    private val mutableState = MutableStateFlow<SessionState>(SessionState.Restoring)
    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    private val lock = Mutex()

    /** The codes this process already handled, so a redelivered callback does not exchange twice. */
    private val handledCodes = mutableSetOf<String>()

    /**
     * Cold start and reconnect (#153 step 5). No well-formed token is signed out. A stored token is checked
     * with `profile`: 401 signs out, an unreachable server keeps the token and opens [SessionState.Offline].
     */
    suspend fun restore() =
        lock.withLock {
            val stored = tokens.load()?.let(TokenShape::accept)
            if (stored == null) {
                signOutAll()
                mutableState.value = SessionState.SignedOut(null)
                return@withLock
            }
            if (mutableState.value !is SessionState.Offline) mutableState.value = SessionState.Restoring
            mutableState.value =
                when (val checked = check(api)) {
                    is Checked.Valid -> SessionState.SignedIn(checked.profile)
                    Checked.Refused -> {
                        signOutAll()
                        SessionState.SignedOut(null)
                    }
                    Checked.Unreachable -> SessionState.Offline
                }
        }

    /** Paste. A shape [TokenShape.accept] refuses never reaches the network. */
    suspend fun signInWithToken(raw: String) =
        lock.withLock {
            val token = TokenShape.accept(raw)
            if (token == null) {
                mutableState.value = SessionState.SignedOut(LoginError.InvalidToken)
                return@withLock
            }
            mutableState.value = SessionState.SigningIn
            mutableState.value = verifyAndSave(token, refused = LoginError.InvalidToken)
        }

    /**
     * The `makarra://auth/finish` callback: exchange the code, check the key with `profile`, then save it.
     * A code seen before in this process, or a callback while signed in, is ignored.
     */
    suspend fun finishHandoff(code: String) =
        lock.withLock {
            val current = mutableState.value
            if (current is SessionState.SignedIn || current is SessionState.Offline || !handledCodes.add(code)) {
                return@withLock
            }
            mutableState.value = SessionState.SigningIn
            mutableState.value =
                when (val issued = exchange(code)) {
                    is Exchanged.Key -> verifyAndSave(issued.token, refused = LoginError.CodeRejected)
                    is Exchanged.Failed -> SessionState.SignedOut(issued.error)
                }
        }

    /** The Custom Tab could not open. */
    fun browserMissing() {
        mutableState.value = SessionState.SignedOut(LoginError.NoBrowser)
    }

    suspend fun signOut() =
        lock.withLock {
            signOutAll()
            mutableState.value = SessionState.SignedOut(null)
        }

    /** Runs a signed-in call. [ApiFailure.Unauthorized] signs out, then is rethrown to the caller. */
    suspend fun <T> authorized(call: suspend (MakarraApi) -> T): T =
        try {
            call(api)
        } catch (failure: ApiFailure.Unauthorized) {
            signOut()
            throw failure
        }

    private suspend fun exchange(code: String): Exchanged =
        try {
            val issued = api.exchangeHandoff(code, deviceName)
            // Android's exchange returns a Talos key (#173); anything else is not saved.
            TokenShape.talosKey(issued.token)?.let(Exchanged::Key) ?: Exchanged.Failed(LoginError.CodeRejected)
        } catch (failure: ApiFailure) {
            Exchanged.Failed(
                when (failure) {
                    is ApiFailure.Network, is ApiFailure.Unavailable -> LoginError.Unreachable
                    else -> LoginError.CodeRejected
                },
            )
        } catch (ignored: SerializationException) {
            // A 2xx without `token`: the server did not hand out a key.
            Exchanged.Failed(LoginError.CodeRejected)
        }

    private suspend fun verifyAndSave(
        token: String,
        refused: LoginError,
    ): SessionState =
        when (val checked = check(apiWith(token))) {
            is Checked.Valid ->
                try {
                    tokens.save(token)
                    SessionState.SignedIn(checked.profile)
                } catch (ignored: GeneralSecurityException) {
                    // The Keystore refused the key; nothing was saved.
                    SessionState.SignedOut(LoginError.Storage)
                } catch (ignored: IOException) {
                    // The token file could not be written; nothing was saved.
                    SessionState.SignedOut(LoginError.Storage)
                }
            Checked.Refused -> SessionState.SignedOut(refused)
            Checked.Unreachable -> SessionState.SignedOut(LoginError.Unreachable)
        }

    private suspend fun check(client: MakarraApi): Checked =
        try {
            Checked.Valid(client.profile())
        } catch (ignored: ApiFailure.Unauthorized) {
            Checked.Refused
        } catch (ignored: ApiFailure) {
            // Network, 5xx, or another refusal that does not say the token is bad: keep it.
            Checked.Unreachable
        } catch (ignored: SerializationException) {
            // A profile this build cannot read is a server problem, not a bad token: keep it.
            Checked.Unreachable
        }

    private sealed interface Checked {
        data class Valid(
            val profile: Profile,
        ) : Checked

        data object Refused : Checked

        data object Unreachable : Checked
    }

    private sealed interface Exchanged {
        @JvmInline
        value class Key(
            val token: String,
        ) : Exchanged

        data class Failed(
            val error: LoginError,
        ) : Exchanged
    }
}
