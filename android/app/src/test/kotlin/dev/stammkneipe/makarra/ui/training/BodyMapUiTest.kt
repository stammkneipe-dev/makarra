package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.model.BodyMapSelection
import dev.stammkneipe.makarra.model.BodySide
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Issue #285: the body map shows each side, announces groups, and turns into a checklist at AX sizes. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class BodyMapUiTest {
    @get:Rule
    val compose = createComposeRule()

    private var toggled: Muscle? = null

    private fun show(
        selection: BodyMapSelection = BodyMapSelection(),
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MakarraTheme {
                    BodyMap(
                        selection = selection,
                        onToggle = { toggled = it },
                        onSide = {},
                        modifier = Modifier.fillMaxWidth().height(420.dp),
                    )
                }
            }
        }
    }

    @Test
    fun aSelectedGroupIsAnnouncedSelectedAndATapTogglesIt() {
        show(selection = BodyMapSelection(muscles = setOf(Muscle.Chest)))

        compose.onNodeWithContentDescription("Brust").assertIsSelected().performClick()

        assertEquals(Muscle.Chest, toggled)
    }

    @Test
    fun theBackSideShowsTheBackGroups() {
        show(selection = BodyMapSelection(side = BodySide.Back))

        compose.onNodeWithContentDescription("Rücken").performClick()

        assertEquals(Muscle.Back, toggled)
    }

    @Test
    fun anAccessibilityScaleShowsTheChecklistInsteadOfTheFigure() {
        show(fontScale = 2f)

        // Beinbeuger is only on the back figure, so its chip proves the checklist.
        compose.onNodeWithText("Beinbeuger").performClick()

        assertEquals(Muscle.Hamstrings, toggled)
    }
}
