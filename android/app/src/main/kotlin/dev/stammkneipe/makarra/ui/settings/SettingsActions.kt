package dev.stammkneipe.makarra.ui.settings

import dev.stammkneipe.makarra.model.PlateSettings
import dev.stammkneipe.makarra.model.Profile

/** What the settings screen can do; the route binds it to the ViewModel and the system intents. */
@Suppress("TooManyFunctions") // One method per settings action; the route binds each to the ViewModel.
interface SettingsActions {
    /** [original] is the profile the form started from, so only changed fields are sent. */
    fun saveProfile(
        original: Profile,
        displayName: String,
        heightText: String,
        target: Int,
    )

    /** Marked joints (issue #438); saved on their own so a tap is one small patch. */
    fun saveLimitations(joints: List<String>) = Unit

    /** Bar weight, enabled plates, and color overrides (ADR-029). */
    fun savePlates(settings: PlateSettings) = Unit

    fun warmups(on: Boolean)

    /** #373: keep the screen on during a live workout; stored on this device only. */
    fun keepScreenOn(on: Boolean)

    fun reminder(on: Boolean)

    /** Opens the Health Connect permission sheet for the ADR-022 types. */
    fun connectHealth() = Unit

    fun revoke(id: String)

    /** Opens the web dashboard; tokens are never minted in the app. */
    fun createToken()

    fun export()

    fun redeem(code: String)

    /** Opens Strava's authorization in the browser; the app returns through makarra://. */
    fun connectStrava() = Unit

    fun disconnectStrava() = Unit

    fun delete()

    /** "Abmelden": the one sign-out of PLAN.md section 10 (token, draft, mirror, outbox), this device only. */
    fun signOut() = Unit

    fun dismiss()
}
