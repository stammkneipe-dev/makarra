package dev.stammkneipe.makarra.training

/**
 * #373: when the live workout may keep the screen on. All three must hold: the user opted in, a workout is
 * running, and the screen is in the foreground. Leaving the composition or the background clears the flag,
 * so the switch never keeps the screen on outside a workout the user is looking at.
 */
object KeepScreenOn {
    fun shouldKeepScreenOn(
        settingOn: Boolean,
        workoutRunning: Boolean,
        foreground: Boolean,
    ): Boolean = settingOn && workoutRunning && foreground
}
