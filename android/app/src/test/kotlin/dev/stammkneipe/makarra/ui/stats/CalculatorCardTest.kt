package dev.stammkneipe.makarra.ui.stats

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Issue #290: the card renders the shared vector's male-average case (see data/calculators-vectors.json). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de")
class CalculatorCardTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aSharedVectorRendersAsOneDecimalInGerman() {
        compose.setContent { MakarraTheme { CalculatorCard(liftKg = 100.0) } }

        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("80")
        fields[1].performTextInput("180")
        fields[2].performTextInput("30")
        fields[3].performTextClearance()
        fields[3].performTextInput("100")

        compose.onNodeWithText("24,7").assertExists()
        compose.onNodeWithText("20,3 %").assertExists()
        compose.onNodeWithText("68,3").assertExists()
        compose.onNodeWithText("69,0").assertExists()
    }

    @Test
    fun outOfRangeValuesAreMarked() {
        compose.setContent { MakarraTheme { CalculatorCard(liftKg = null) } }

        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("25")
        fields[1].performTextInput("180")
        fields[2].performTextInput("30")
        fields[3].performTextInput("100")

        compose.onNodeWithText("Bitte die markierten Werte prüfen.").assertExists()
    }
}
