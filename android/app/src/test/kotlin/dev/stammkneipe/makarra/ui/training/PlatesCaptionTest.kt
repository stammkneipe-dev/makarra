package dev.stammkneipe.makarra.ui.training

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.model.PlateColorKey
import dev.stammkneipe.makarra.model.PlateSettings
import dev.stammkneipe.makarra.model.Plates
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.ui.Light
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.settings.SettingsActions
import dev.stammkneipe.makarra.ui.settings.SettingsScreen
import dev.stammkneipe.makarra.ui.settings.SettingsState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * ADR-029: the barbell caption in the live row and the plates section in settings,
 * rendered light and dark for the PR screenshots (Robolectric software rendering).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w411dp-h891dp")
class PlatesCaptionTest {
    @get:Rule
    val compose = createComposeRule()

    private val settings = PlateSettings(plateColors = mapOf("20" to PlateColorKey.Black.name.lowercase()))

    @Test
    fun captionSpeaksThePlatesPerSide() {
        compose.setContent {
            MakarraTheme {
                Column {
                    PlatesCaption(Plates.perSide(60.0, 20.0, Plates.ALL_PLATES), settings)
                    PlateBar(listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25), settings, height = 36.dp)
                }
            }
        }
        compose.onNodeWithContentDescription("pro Seite 20 Kilogramm.").assertExists()
        assertEqualsToken(PlateColorKey.Black, settings.colorKeyFor(20.0))
        shoot("plates-caption-light.png")
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-night")
    fun captionInDarkMode() {
        compose.setContent {
            MakarraTheme {
                PlatesCaption(Plates.perSide(87.5, 20.0, listOf(20.0, 10.0, 5.0)), settings)
            }
        }
        compose
            .onNodeWithContentDescription(
                "pro Seite 20, 10 und 5 Kilogramm. nächstes Gewicht 90 Kilogramm, plus 2,5 Kilogramm.",
            ).assertExists()
        shoot("plates-caption-dark.png")
    }

    @Test
    fun settingsSectionWithChangedColor() {
        val profile =
            Profile(
                displayName = "Demo",
                heightCm = 183,
                weeklyStrengthTarget = 3,
                latestBodyweight = null,
                plateColors = mapOf("25" to "blue"),
            )
        val state =
            SettingsState(
                profile = Load.Ready(profile),
                tokens = Load.Ready(emptyList()),
            )
        compose.setContent {
            MakarraTheme {
                SettingsScreen(state = state, actions = NoopSettingsActions)
            }
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Stangengewicht"))
        shoot("plates-settings-light.png")
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-night")
    fun settingsSectionWithChangedColorDark() {
        val profile =
            Profile(
                displayName = "Demo",
                heightCm = 183,
                weeklyStrengthTarget = 3,
                latestBodyweight = null,
                plateColors = mapOf("25" to "blue"),
            )
        val state =
            SettingsState(
                profile = Load.Ready(profile),
                tokens = Load.Ready(emptyList()),
            )
        compose.setContent {
            MakarraTheme {
                SettingsScreen(state = state, actions = NoopSettingsActions)
            }
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Stangengewicht"))
        shoot("plates-settings-dark.png")
    }

    private fun assertEqualsToken(
        expected: PlateColorKey,
        actual: PlateColorKey,
    ) {
        org.junit.Assert.assertEquals(expected, actual)
        org.junit.Assert.assertEquals(Light.plateBlack, plateCanvasColor(actual, dark = false))
    }

    private fun shoot(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/reports/plates")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private object NoopSettingsActions : SettingsActions {
        override fun saveProfile(
            original: Profile,
            displayName: String,
            heightText: String,
            target: Int,
        ) = Unit

        override fun warmups(on: Boolean) = Unit

        override fun keepScreenOn(on: Boolean) = Unit

        override fun reminder(on: Boolean) = Unit

        override fun revoke(id: String) = Unit

        override fun createToken() = Unit

        override fun export() = Unit

        override fun redeem(code: String) = Unit

        override fun delete() = Unit

        override fun dismiss() = Unit
    }
}
