package dev.stammkneipe.makarra

import androidx.compose.ui.graphics.Color
import dev.stammkneipe.makarra.ui.DarkColors
import dev.stammkneipe.makarra.ui.LightColors
import dev.stammkneipe.makarra.ui.NavLayout
import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals

/** #152 steps 1, 2, and 4. */
class ShellRulesTest {
    @Test
    fun barBelow840dpRailFrom840dp() {
        assertEquals(NavLayout.Bar, NavLayout.forWidth(411))
        assertEquals(NavLayout.Bar, NavLayout.forWidth(839))
        assertEquals(NavLayout.Rail, NavLayout.forWidth(840))
        assertEquals(NavLayout.Rail, NavLayout.forWidth(1280))
    }

    @Test
    fun localeIsTheSystemLanguageWhenShippedElseGerman() {
        assertEquals("de", appLocale(Locale.GERMANY))
        assertEquals("en", appLocale(Locale.US))
        assertEquals("es", appLocale(Locale.forLanguageTag("es-MX")))
        assertEquals("de", appLocale(Locale.FRANCE))
        assertEquals("de", appLocale(Locale.JAPAN))
    }

    @Test
    fun themeUsesTheDesignTokensNotDynamicColor() {
        // Primary is the iOS prominent-button fill (kraftFill, white text AA) in both modes.
        assertEquals(Color(0xFFC4411A), LightColors.primary)
        assertEquals(Color(0xFFC4411A), DarkColors.primary)
        assertEquals(Color(0xFF4E7D1A), LightColors.secondary)
        assertEquals(Color(0xFF35698F), LightColors.tertiary)
        assertEquals(Color(0xFFF4EFE6), LightColors.background)
        assertEquals(Color(0xFF121212), DarkColors.background)
        assertEquals(Color(0xFFFBF8F2), LightColors.surface)
        assertEquals(Color(0xFF1C1C1C), DarkColors.surface)
        assertEquals(Color(0xFF1F1B16), LightColors.onSurface)
        assertEquals(Color(0xFFEDEAE4), DarkColors.onSurface)
        assertEquals(Color(0xFFB3261E), LightColors.error)
    }
}
