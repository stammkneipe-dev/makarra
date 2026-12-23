package dev.stammkneipe.makarra.ui.onboarding

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.ProfilePatch
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.ui.planning.run
import dev.stammkneipe.makarra.ui.settings.GymStore
import dev.stammkneipe.makarra.ui.settings.ProfileMirror
import dev.stammkneipe.makarra.ui.settings.SettingsDeps
import dev.stammkneipe.makarra.ui.settings.SettingsLocal
import dev.stammkneipe.makarra.ui.settings.WeeklyReminder
import dev.stammkneipe.makarra.ui.tracking.bike
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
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

private class GateApi : MakarraApi by unexpected {
    var sessionList: List<Session> = emptyList()
    var currentRun: ProgramRun? = null
    var offline = false
    var exportCalls = 0
    val patches = mutableListOf<ProfilePatch>()

    override suspend fun sessions(
        type: WorkoutType?,
        includeSwim: Boolean,
        limit: Int,
        before: String?,
    ): List<Session> {
        if (offline) throw ApiFailure.Network(IOException("offline"))
        return sessionList
    }

    override suspend fun currentProgramRun(): ProgramRun? = currentRun

    override suspend fun exportJson(): String {
        exportCalls += 1
        return """{"user":{"id":"u-1","email":"a@example.org","created_at":"2026-12-01T00:00:00Z"},"sessions":[]}"""
    }

    override suspend fun updateProfile(patch: ProfilePatch): Profile {
        patches += patch
        return Profile("A", null, patch.weeklyStrengthTarget ?: 2, null)
    }
}

private class MemorySeen : OnboardingSeenStore {
    val seen = mutableSetOf<String>()

    override suspend fun seen(account: String) = account in seen

    override suspend fun markSeen(account: String) {
        seen += account
    }
}

private class Reminder : WeeklyReminder {
    var target: Int? = null

    override suspend fun enabled() = false

    override suspend fun setEnabled(on: Boolean) = Unit

    override suspend fun rememberTarget(target: Int) {
        this.target = target
    }

    override suspend fun rememberWeeks(weeks: WeeksResponse) = Unit
}

class OnboardingGateTest {
    private val api = GateApi()
    private val seen = MemorySeen()
    private val gate = OnboardingGate(api, seen)

    @Test
    fun ruleShowsOnlyUnseenFreshAccounts() {
        assertTrue(shouldShowOnboarding(seen = false, AccountHistory.Fresh))
        assertFalse(shouldShowOnboarding(seen = true, AccountHistory.Fresh))
        assertFalse(shouldShowOnboarding(seen = false, AccountHistory.Used))
        assertFalse(shouldShowOnboarding(seen = false, AccountHistory.Unknown))
    }

    @Test
    fun freshAccountIsGreetedByItsUserId() = runTest { assertEquals("u-1", gate.accountToGreet()) }

    @Test
    fun accountWithASessionIsNotGreetedAndNoExportIsRead() =
        runTest {
            api.sessionList = listOf(Session.Bike(bike("s1")))
            assertNull(gate.accountToGreet())
            assertEquals(0, api.exportCalls)
        }

    @Test
    fun accountWithARunningProgramIsNotGreeted() =
        runTest {
            api.currentRun = run("r1")
            assertNull(gate.accountToGreet())
        }

    @Test
    fun offlineIsNotGreeted() =
        runTest {
            api.offline = true
            assertNull(gate.accountToGreet())
        }

    @Test
    fun seenAccountIsNotGreetedAgain() =
        runTest {
            gate.markSeen("u-1")
            assertNull(gate.accountToGreet())
        }

    private fun controller(reminder: Reminder = Reminder()) =
        OnboardingController(
            gate,
            SettingsDeps(
                api = api,
                baseUrl = "http://127.0.0.1:8787",
                profiles =
                    object : ProfileMirror {
                        override suspend fun refresh() = Unit

                        override suspend fun profile(): Profile? = null
                    },
                local = SettingsLocal(TrainingPrefs.Defaults, reminder),
                onSignedOut = {},
                gyms = GymStore(api) {},
            ),
        ) { "de" }

    @Test
    fun finishSendsTheTargetAndMarksSeen() =
        runTest {
            val reminder = Reminder()
            val onboarding = controller(reminder)
            onboarding.check()
            assertIs<OnboardingShow.FirstRun>(onboarding.show.value)
            onboarding.finish(Frequency.FiveToSix)
            assertEquals(listOf(ProfilePatch(weeklyStrengthTarget = 5)), api.patches)
            assertEquals(5, reminder.target)
            assertEquals(OnboardingShow.Hidden, onboarding.show.value)
            assertEquals(setOf("u-1"), seen.seen)
        }

    @Test
    fun finishCoachSyncsTheWeeklyGoalToTheStartedProgram() =
        runTest {
            val reminder = Reminder()
            val onboarding = controller(reminder)
            onboarding.check()
            assertIs<OnboardingShow.FirstRun>(onboarding.show.value)
            api.currentRun = run("r1") // sessionsPerWeek = 3
            onboarding.finishCoach()
            assertEquals(listOf(ProfilePatch(weeklyStrengthTarget = 3)), api.patches)
            assertEquals(3, reminder.target)
            assertEquals(OnboardingShow.Hidden, onboarding.show.value)
            assertEquals(setOf("u-1"), seen.seen)
        }

    @Test
    fun skipMarksSeenWithoutPatchAndReplayMarksNothing() =
        runTest {
            val onboarding = controller()
            onboarding.check()
            onboarding.skip()
            assertTrue(api.patches.isEmpty())
            assertEquals(setOf("u-1"), seen.seen)
            seen.seen.clear()
            onboarding.replay()
            assertEquals(OnboardingShow.Replay, onboarding.show.value)
            onboarding.skip()
            assertTrue(seen.seen.isEmpty())
        }
}
