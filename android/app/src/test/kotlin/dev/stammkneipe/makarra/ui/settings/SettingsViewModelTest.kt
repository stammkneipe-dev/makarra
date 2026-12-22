package dev.stammkneipe.makarra.ui.settings

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ApiTokenInfo
import dev.stammkneipe.makarra.model.ApiTokenKind
import dev.stammkneipe.makarra.model.CodeRedemption
import dev.stammkneipe.makarra.model.Entitlement
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.ProfilePatch
import dev.stammkneipe.makarra.model.StravaConnection
import dev.stammkneipe.makarra.model.Tier
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.ui.planning.Load
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val unexpected: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { _, method, _ ->
        throw AssertionError("unexpected API call ${method.name}")
    } as MakarraApi

private val profile = Profile("Henry", 182, 3, null)

private class SettingsFakeApi : MakarraApi by unexpected {
    val calls = mutableListOf<String>()
    val patches = mutableListOf<ProfilePatch>()
    var deleteReply: (String) -> Unit = {}
    var redeemReply: (String) -> CodeRedemption = { CodeRedemption.Link("https://example.org/x", "Rabatt") }
    var tokenList =
        listOf(
            ApiTokenInfo("t1", "Coach", "2026-12-01T00:00:00Z", null, null, ApiTokenKind.Talos),
            ApiTokenInfo("t2", "Alt", "2025-01-01T00:00:00Z", null, null, ApiTokenKind.Legacy),
            ApiTokenInfo("t3", "Weg", "2025-01-01T00:00:00Z", null, "2025-02-01T00:00:00Z"),
        )

    override suspend fun updateProfile(patch: ProfilePatch): Profile {
        calls += "updateProfile"
        patches += patch
        return profile.copy(weeklyStrengthTarget = patch.weeklyStrengthTarget ?: profile.weeklyStrengthTarget)
    }

    var strava = StravaConnection(enabled = false, connected = false)

    override suspend fun stravaConnection(): StravaConnection = strava

    override suspend fun disconnectStrava() {
        calls += "disconnectStrava"
        strava = strava.copy(connected = false)
    }

    override suspend fun tokens(): List<ApiTokenInfo> {
        calls += "tokens"
        return tokenList
    }

    override suspend fun revokeToken(id: String) {
        calls += "revokeToken $id"
        tokenList = tokenList.filter { it.id != id }
    }

    override suspend fun exportJson(): String {
        calls += "exportJson"
        return """{"sessions":[]}"""
    }

    override suspend fun deleteAccount(email: String) {
        calls += "deleteAccount $email"
        deleteReply(email)
    }

    override suspend fun entitlement(): Entitlement {
        calls += "entitlement"
        return Entitlement.None
    }

    override suspend fun redeemCode(code: String): CodeRedemption {
        calls += "redeemCode $code"
        return redeemReply(code)
    }
}

private class MemoryMirror : ProfileMirror {
    var refreshes = 0

    override suspend fun refresh() {
        refreshes += 1
    }

    override suspend fun profile(): Profile = profile
}

private class MemoryReminder : WeeklyReminder {
    var on = false
    var target: Int? = null

    override suspend fun enabled() = on

    override suspend fun setEnabled(on: Boolean) {
        this.on = on
    }

    override suspend fun rememberTarget(target: Int) {
        this.target = target
    }

    override suspend fun rememberWeeks(weeks: WeeksResponse) = Unit
}

private class MemoryPrefs : TrainingPrefs {
    var warmups = TrainingPrefs.SUGGEST_WARMUPS_DEFAULT
    var keepScreenOn = TrainingPrefs.KEEP_SCREEN_ON_DEFAULT

    override suspend fun suggestWarmups() = warmups

    override suspend fun setSuggestWarmups(on: Boolean) {
        warmups = on
    }

    override suspend fun keepScreenOn() = keepScreenOn

    override suspend fun setKeepScreenOn(on: Boolean) {
        keepScreenOn = on
    }
}

/** #165 acceptance and #214's warm-up switch, against a fake API. */
class SettingsViewModelTest {
    private val api = SettingsFakeApi()
    private val prefs = MemoryPrefs()
    private val reminder = MemoryReminder()
    private var signOuts = 0
    private val model = SettingsViewModel(api, { signOuts += 1 }, MemoryMirror(), SettingsLocal(prefs, reminder))

    @Test
    fun signOutRunsTheOneSignOutWithoutAServerCall() =
        runTest {
            model.signOut()

            assertEquals(1, signOuts)
            assertEquals(emptyList(), api.calls)
        }

    @Test
    fun deleteSendsTheTypedEmailAndSignsOutOnlyOnSuccess() =
        runTest {
            api.deleteReply = {
                throw ApiFailure.Validation(ErrorBody(ErrorCode.Validation, "Email does not match.", null))
            }
            model.deleteAccount("wrong@example.org")

            assertEquals(0, signOuts)
            val failure = assertIs<ApiFailure.Validation>(model.state.value.failure)
            assertEquals("Email does not match.", failure.body.message)

            api.deleteReply = {}
            model.deleteAccount(" user@example.org ")

            assertEquals(listOf("deleteAccount wrong@example.org", "deleteAccount user@example.org"), api.calls)
            assertEquals(1, signOuts)
        }

    @Test
    fun aNonHttpsLinkDoesNotOpen() {
        assertNull(linkToOpen(CodeRedemption.Link("http://example.org/x", "x")))
        assertNull(linkToOpen(CodeRedemption.Link("javascript:alert(1)", "x")))
        assertNull(linkToOpen(CodeRedemption.Link("intent://scan#Intent;end", "x")))
        assertNull(linkToOpen(CodeRedemption.Link("not a url", "x")))
        assertNull(linkToOpen(CodeRedemption.Program("gzclp", "GZCLP", "x")))
        assertEquals("https://example.org/x", linkToOpen(CodeRedemption.Link("https://example.org/x", "x")))
    }

    @Test
    fun redeemReturnsWhatTheServerUnlocked() =
        runTest {
            api.redeemReply = { CodeRedemption.Link("http://insecure.example.org", "Link") }
            val redeemed = model.redeem(" CODE-1 ")

            assertEquals(listOf("redeemCode CODE-1"), api.calls)
            assertNull(redeemed?.let(::linkToOpen))
            assertEquals(
                "Link",
                model.state.value.redeemed
                    ?.label,
            )
        }

    @Test
    fun theTargetStepperRefusesZeroAndFifteen() =
        runTest {
            assertEquals(1, WeeklyTarget.step(1, -1))
            assertEquals(14, WeeklyTarget.step(14, 1))
            assertEquals(4, WeeklyTarget.step(3, 1))

            model.saveProfile(ProfilePatch(weeklyStrengthTarget = 0))
            model.saveProfile(ProfilePatch(weeklyStrengthTarget = 15))
            assertTrue(api.patches.isEmpty())

            model.saveProfile(ProfilePatch(weeklyStrengthTarget = 14))
            assertEquals(listOf(ProfilePatch(weeklyStrengthTarget = 14)), api.patches)
            assertEquals(14, reminder.target)
        }

    @Test
    fun thePatchHasOnlyTheChangedFields() {
        assertEquals(ProfilePatch(), profilePatch(profile, "Henry", "182", 3))
        assertEquals(ProfilePatch(heightCm = 180), profilePatch(profile, " Henry ", "180", 3))
        assertEquals(ProfilePatch(displayName = "H", weeklyStrengthTarget = 5), profilePatch(profile, "H", "182", 5))
    }

    @Test
    fun anUnchangedProfileSendsNothing() =
        runTest {
            model.saveProfile(profilePatch(profile, "Henry", "182", 3))
            assertTrue(api.calls.isEmpty())
        }

    @Test
    fun loadListsActiveTokensOfBothKindsAndTheTier() =
        runTest {
            model.load()

            val tokens = assertIs<Load.Ready<List<ApiTokenInfo>>>(model.state.value.tokens).value
            assertEquals(listOf(ApiTokenKind.Talos, ApiTokenKind.Legacy), tokens.map { it.kind })
            assertEquals(Tier.None, model.state.value.tier)
            assertEquals(listOf("tokens", "entitlement"), api.calls)
            assertEquals(3, reminder.target)

            model.revoke("t1")
            val left = assertIs<Load.Ready<List<ApiTokenInfo>>>(model.state.value.tokens).value
            assertEquals(listOf("t2"), left.map { it.id })
        }

    @Test
    fun exportReturnsTheServerJson() =
        runTest {
            assertEquals("""{"sessions":[]}""", model.export())
        }

    @Test
    fun warmupsAndReminderAreLocalSwitchesDefaultOff() =
        runTest {
            model.load()
            assertFalse(model.state.value.suggestWarmups)
            assertFalse(model.state.value.reminder)

            model.setSuggestWarmups(true)
            model.setReminder(true)

            assertTrue(prefs.warmups)
            assertTrue(reminder.on)
            assertFalse(api.calls.any { it.contains("Warm") })
        }

    @Test
    fun stravaDisconnectReloadsTheRow() =
        runTest {
            api.strava = StravaConnection(enabled = true, connected = true)
            model.load()
            assertEquals(
                true,
                model.state.value.strava
                    ?.connected,
            )

            model.disconnectStrava()

            assertEquals(
                false,
                model.state.value.strava
                    ?.connected,
            )
            assertTrue(api.calls.contains("disconnectStrava"))
        }

    @Test
    fun keepScreenOnIsLocalDefaultOffAndPersistsTheToggle() =
        runTest {
            model.load()
            assertFalse(model.state.value.keepScreenOn)

            model.setKeepScreenOn(true)

            assertTrue(prefs.keepScreenOn)
            assertTrue(model.state.value.keepScreenOn)
            // Device only: the only server calls are the token list and the tier.
            assertEquals(listOf("tokens", "entitlement"), api.calls)
        }

    @Test
    fun noReferenceToTheGoldPack() {
        val roots = listOf(File("src/main"), File("../core/network/src/main"))
        val hits =
            roots
                .flatMap { it.walkTopDown().filter(File::isFile).toList() }
                .filter { "entitlement/assets/gold" in it.readText() }
        assertTrue(hits.isEmpty(), hits.toString())
    }
}
