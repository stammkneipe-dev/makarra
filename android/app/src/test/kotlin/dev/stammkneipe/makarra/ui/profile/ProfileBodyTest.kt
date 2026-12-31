package dev.stammkneipe.makarra.ui.profile

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.LatestBodyweight
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Profil's links: all workouts go to Progress → Verlauf, settings to the settings screens. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de")
class ProfileBodyTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun allTrainingsAndSettingsLinksCallTheirDestinations() {
        var all = false
        var settings = false
        compose.setContent {
            MakarraTheme {
                ProfileBody(
                    profile = null,
                    recent = emptyList(),
                    links =
                        ProfileLinks(
                            allTrainings = { all = true },
                            settings = { settings = true },
                        ),
                )
            }
        }

        compose.onNodeWithText("Alle Trainings").performScrollTo().performClick()
        compose.onNodeWithText("Einstellungen").performScrollTo().performClick()

        assertTrue(all, "Alle Trainings")
        assertTrue(settings, "Einstellungen")
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w360dp-h740dp")
    fun arabicProfileKeepsEditAndStudiosIndependentAtLargeText() {
        val calls = mutableListOf<String>()
        val profile = Profile("Alex Morgan", null, 3, null)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MakarraTheme {
                    ProfileBody(
                        profile = profile,
                        recent = emptyList(),
                        links = ProfileLinks(edit = { calls += "edit" }, studios = { calls += "studios" }),
                    )
                }
            }
        }
        compose
            .onNodeWithText("تعديل الأهداف والملف")
            .performScrollTo()
            .assertHeightIsAtLeast(Dash.touchTarget)
            .performClick()
        compose.onNodeWithText("الصالات والمعدات").performScrollTo().performClick()
        assertEquals(listOf("edit", "studios"), calls)
    }

    @Test
    fun bodyweightUsesTheGermanDecimalSeparator() {
        val profile =
            Profile(
                displayName = "Henry",
                heightCm = null,
                weeklyStrengthTarget = 3,
                latestBodyweight = LatestBodyweight(CalendarDate("2026-12-08"), 72.6),
            )
        compose.setContent {
            MakarraTheme {
                ProfileBody(profile = profile, recent = emptyList(), links = ProfileLinks())
            }
        }

        compose.onNodeWithText("72,6", substring = true).assertExists()
    }
}
