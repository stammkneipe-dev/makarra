package dev.stammkneipe.makarra.ui.onboarding

import dev.stammkneipe.makarra.model.ProfilePatch
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.ui.home.EquipmentStore
import dev.stammkneipe.makarra.ui.home.MemoryEquipmentStore
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.signedIn
import dev.stammkneipe.makarra.ui.settings.SettingsDeps
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the onboarding covers the shell, and why. */
sealed interface OnboardingShow {
    data object Hidden : OnboardingShow

    /** After sign-in of a fresh account; finishing or skipping marks [account] as seen. */
    data class FirstRun(
        val account: String,
    ) : OnboardingShow

    /** Opened again from Einstellungen; nothing is marked. */
    data object Replay : OnboardingShow
}

/** How the onboarding ended: the chosen frequency always, and the program to open, if any. */
data class OnboardingResult(
    val frequency: Frequency,
    val openProgram: String?,
    val equipment: Equipment = Equipment.Gym,
)

/**
 * The onboarding's state across the app. [check] runs after each sign-in; [finish] sends the weekly target
 * through the settings' profile path (PATCH, then the mirror and the reminder), so the ring matches from day one.
 */
class OnboardingController(
    private val gate: OnboardingGate,
    private val settings: SettingsDeps,
    private val equipment: EquipmentStore = MemoryEquipmentStore(),
    private val locale: () -> String,
) {
    private val mutableShow = MutableStateFlow<OnboardingShow>(OnboardingShow.Hidden)
    val show: StateFlow<OnboardingShow> = mutableShow.asStateFlow()

    private var checked = false

    /** Once per process and sign-in; a fresh, unseen account opens the onboarding. */
    suspend fun check() {
        if (checked) return
        checked = true
        gate.accountToGreet()?.let { mutableShow.value = OnboardingShow.FirstRun(it) }
    }

    /** Sign-out: the next account is checked again. */
    fun reset() {
        checked = false
        mutableShow.value = OnboardingShow.Hidden
    }

    fun replay() {
        mutableShow.value = OnboardingShow.Replay
    }

    /** The built-in programs for the plan step; empty when the server is unreachable. */
    suspend fun programs(): List<Program> =
        when (val listed = signedIn(settings.onSignedOut) { settings.api.programs(locale()) }) {
            is Call.Ok -> listed.value
            is Call.Err -> emptyList()
        }

    /** A skip on any step: hidden and seen, the server target untouched. */
    suspend fun skip() = close()

    /** [answer] seeds "Meine Ausstattung" unless it was already set in Einstellungen. */
    suspend fun finish(
        frequency: Frequency,
        answer: Equipment = Equipment.Gym,
    ) {
        equipment.saveIfUnset(answer.homeEquipment)
        val patch = ProfilePatch(weeklyStrengthTarget = frequency.weeklyTarget)
        val saved = signedIn(settings.onSignedOut) { settings.api.updateProfile(patch) }
        if (saved is Call.Ok) {
            settings.local.reminder.rememberTarget(saved.value.weeklyStrengthTarget)
            signedIn(settings.onSignedOut) { settings.profiles.refresh() }
        }
        close()
    }

    /** The coach path's finish: the start card was confirmed and a program started. Sync the weekly
     * goal to the started program's days per week, the way the self path does from the frequency answer. */
    suspend fun finishCoach() {
        when (val run = signedIn(settings.onSignedOut) { settings.api.currentProgramRun() }) {
            is Call.Ok ->
                run.value?.sessionsPerWeek?.let { days ->
                    val patch = ProfilePatch(weeklyStrengthTarget = days)
                    val saved = signedIn(settings.onSignedOut) { settings.api.updateProfile(patch) }
                    if (saved is Call.Ok) {
                        settings.local.reminder.rememberTarget(saved.value.weeklyStrengthTarget)
                        signedIn(settings.onSignedOut) { settings.profiles.refresh() }
                    }
                }
            is Call.Err -> Unit
        }
        close()
    }

    private suspend fun close() {
        val shown = mutableShow.value
        if (shown is OnboardingShow.FirstRun) gate.markSeen(shown.account)
        mutableShow.value = OnboardingShow.Hidden
    }
}
