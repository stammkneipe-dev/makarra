package dev.stammkneipe.makarra

import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.LegacyTarget
import dev.stammkneipe.makarra.ui.ProgressRoute
import dev.stammkneipe.makarra.ui.initialsOf
import dev.stammkneipe.makarra.ui.legacyTarget
import dev.stammkneipe.makarra.ui.profile.ProfileRoute
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Old widget, shortcut and deep-link names still reach their new home after the navigation rework. */
class LegacyNavTest {
    @Test
    fun oldTabsMapToTheNewDestinations() {
        assertEquals(LegacyTarget(AppDestination.Today), legacyTarget("Kraft"))
        assertEquals(LegacyTarget(AppDestination.Progress, ProgressRoute.BODY), legacyTarget("Tracking"))
        assertEquals(LegacyTarget(AppDestination.Progress, ProgressRoute.HISTORY), legacyTarget("History"))
        assertEquals(LegacyTarget(AppDestination.Today, ProfileRoute.SETTINGS), legacyTarget("Settings"))
    }

    @Test
    fun currentNamesKeepWorking() {
        AppDestination.entries.forEach { destination ->
            assertEquals(LegacyTarget(destination), legacyTarget(destination.name))
        }
    }

    @Test
    fun unknownNamesOpenNothing() {
        assertNull(legacyTarget(null))
        assertNull(legacyTarget("Nope"))
    }

    @Test
    fun profileInitialsComeFromTheDisplayName() {
        assertEquals("AB", initialsOf("Alex Beispiel"))
        assertEquals("A", initialsOf("alex"))
        assertEquals("", initialsOf("   "))
    }
}
