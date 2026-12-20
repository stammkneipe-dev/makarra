package dev.stammkneipe.makarra.ui.profile

/** Routes of the Profil graph. Profil is not a tab; every main page opens it from its top bar. */
object ProfileRoute {
    const val GRAPH = "profile"

    /** The profile overview: name, weekly goal, real numbers, recent workouts and links. */
    const val ROOT = "profile/home"

    /** Profil → Einstellungen, which keeps every settings screen of the old tab. */
    const val SETTINGS = "profile/settings"
}
