package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.health.HealthPermissions
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsControlsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun onlyAvailableHealthPermissionsHaveAnActionAtLargeFontSizes() {
        var access by mutableStateOf<HealthAccess>(HealthAccess.Unavailable)
        var requests = 0
        RuntimeEnvironment.setFontScale(1.6f)
        compose.setContent {
            MakarraTheme { Column { HealthRow(access) { requests++ } } }
        }

        compose.onNodeWithText("Verbinden").assertDoesNotExist()
        compose.onNodeWithText("Rechte").assertDoesNotExist()
        compose.runOnIdle { access = HealthAccess.NotGranted }
        compose.onNodeWithText("Nicht verbunden.", substring = true).assertWidthIsAtLeast(300.dp)
        compose.onNodeWithText("Verbinden").assertHeightIsAtLeast(Dash.touchTarget).performClick()
        compose.runOnIdle { access = HealthAccess.Granted(HealthPermissions.writable, emptySet()) }
        compose.onNodeWithText("Verbinden").assertDoesNotExist()
        compose.onNodeWithText("Rechte").assertIsDisplayed().performClick()
        assertEquals(2, requests)
    }

    @Test
    fun longDeviceValueDoesNotSqueezeTheLabelIntoSingleCharacters() {
        RuntimeEnvironment.setFontScale(1.6f)
        compose.setContent {
            MakarraTheme { SettingsValue("Gerät", "Android device with a particularly long model description") }
        }
        compose.onNodeWithText("Gerät", useUnmergedTree = true).assertWidthIsAtLeast(48.dp)
    }
}
