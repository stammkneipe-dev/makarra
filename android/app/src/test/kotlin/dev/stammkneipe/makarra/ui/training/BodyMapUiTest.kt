package dev.stammkneipe.makarra.ui.training

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.SessionProposalEntry
import dev.stammkneipe.makarra.training.exercise
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w411dp-h891dp")
class BodyMapUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val model =
        SessionBuilderViewModel {
            listOf(SessionProposalEntry(exercise("bench").copy(displayName = "Bankdrücken"), it))
        }

    private fun show(
        fontScale: Float = 1f,
        dark: Boolean = false,
    ) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MakarraTheme(darkTheme = dark) {
                    SessionBuilderScreen(
                        state = model.state.collectAsState().value,
                        actions =
                            SessionBuilderActions(
                                model::toggle,
                                model::editSelection,
                                model::load,
                                model::remove,
                                model::replace,
                                model::add,
                                {},
                                {},
                            ),
                        loadCatalog = { emptyList() },
                    )
                }
            }
        }
    }

    @Test
    fun aSelectedGroupIsAnnouncedSelectedAndATapTogglesIt() {
        show()
        compose.onNodeWithText("Übungen vorschlagen").assertIsNotEnabled()
        compose.onNodeWithText("Brust").performClick().assertIsSelected()
        compose.onNodeWithText("Rücken").performClick().assertIsSelected()
        shoot("light")
        compose.onNodeWithText("Brust").performClick()
        assertEquals(listOf(Muscle.Back), model.state.value.selection.ordered)
        compose.onNodeWithText("Übungen vorschlagen").performClick()
        compose.onNodeWithText("Bankdrücken").assertExists()
        compose.onNodeWithText("Entfernen").performClick()
        compose.onNodeWithText("Training starten").assertIsNotEnabled()
        compose.onNodeWithText("Übung hinzufügen").assertExists()
    }

    @Test
    fun bothViewsShareOneSelection() {
        show(dark = true)
        compose.onNodeWithText("Schultern").performClick()
        compose.onNodeWithText("Beinbeuger").performClick()
        shoot("dark")
        assertEquals(listOf(Muscle.Shoulders, Muscle.Hamstrings), model.state.value.selection.ordered)
    }

    @Test
    fun theDrawingUsesEachArmInsteadOfTheirMidpoint() {
        val art = BodyMapArt(RuntimeEnvironment.getApplication())
        assertEquals(Muscle.entries.toSet(), art.muscles.keys)
        assertEquals(Muscle.Biceps, art.hit(Offset(48f, 115f), 1f))
        assertEquals(Muscle.Biceps, art.hit(Offset(152f, 115f), 1f))
        assertEquals(Muscle.Back, art.hit(Offset(295f, 110f), 1f))
        assertEquals(null, art.hit(Offset(210f, 120f), 1f))
    }

    @Test
    fun theLastGroupIsReachableAtDoubleTextSize() {
        show(fontScale = 2f)
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Beinbeuger"))
        compose.onNodeWithText("Beinbeuger").performClick().assertIsSelected()
        shoot("large")
        assertEquals(listOf(Muscle.Hamstrings), model.state.value.selection.ordered)
    }

    private fun shoot(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/reports/body-map").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
