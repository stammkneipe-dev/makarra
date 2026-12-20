package dev.stammkneipe.makarra.ui.profile

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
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
}
