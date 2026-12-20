package dev.stammkneipe.makarra.ui

import dev.stammkneipe.makarra.ui.profile.ProfileRoute

/** Where an old external identifier leads now: the tab, and the screen inside it when the old tab was one. */
data class LegacyTarget(
    val destination: AppDestination,
    val route: String? = null,
)

/**
 * Maps the tab names widgets, shortcuts and old deep links used before the navigation rework:
 * Kraft → Heute, Tracking → Fortschritt/Körper, Verlauf → Fortschritt/Verlauf, Einstellungen → Profil/Einstellungen.
 * Exact current names keep working. Unknown names open nothing.
 */
fun legacyTarget(name: String?): LegacyTarget? =
    when (name) {
        "Kraft" -> LegacyTarget(AppDestination.Today)
        "Tracking" -> LegacyTarget(AppDestination.Progress, ProgressRoute.BODY)
        "History" -> LegacyTarget(AppDestination.Progress, ProgressRoute.HISTORY)
        "Settings" -> LegacyTarget(AppDestination.Today, ProfileRoute.SETTINGS)
        else -> AppDestination.entries.firstOrNull { it.name == name }?.let { LegacyTarget(it) }
    }
