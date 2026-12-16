package dev.stammkneipe.makarra.training

import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Issue #373: the screen stays on only with the setting on, a running workout, and the app in front. */
class KeepScreenOnTest {
    @Test
    fun allThreeMustHold() {
        assertTrue(KeepScreenOn.shouldKeepScreenOn(settingOn = true, workoutRunning = true, foreground = true))
    }

    @Test
    fun theSettingOffWins() {
        assertFalse(KeepScreenOn.shouldKeepScreenOn(settingOn = false, workoutRunning = true, foreground = true))
    }

    @Test
    fun noRunningWorkoutKeepsNothingOn() {
        assertFalse(KeepScreenOn.shouldKeepScreenOn(settingOn = true, workoutRunning = false, foreground = true))
    }

    @Test
    fun theBackgroundAndTheLeftScreenClearIt() {
        assertFalse(KeepScreenOn.shouldKeepScreenOn(settingOn = true, workoutRunning = true, foreground = false))
        assertFalse(KeepScreenOn.shouldKeepScreenOn(settingOn = false, workoutRunning = false, foreground = false))
    }
}
