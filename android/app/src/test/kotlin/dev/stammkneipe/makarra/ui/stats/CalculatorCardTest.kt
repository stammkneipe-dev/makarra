package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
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
        fields[2].performTextInput("180")
        fields[3].performTextInput("30")
        fields[1].performTextClearance()
        fields[1].performTextInput("100")

        for (value in listOf("24,7", "20,3 %", "68,3", "69,0")) {
            compose.onNodeWithText(value, useUnmergedTree = true).assertExists()
        }
        compose.onNodeWithContentDescription("BMI, 24,7, Normalgewicht · CDC").assertExists()
        compose.onNodeWithContentDescription("Körperfett, 20,3 %, Schätzung nach Deurenberg").assertExists()
        compose.onNodeWithContentDescription("FFMI, 19,7, Fettfreie Masse pro m²").assertExists()
        compose.onNodeWithContentDescription("Auf 1,80 m normiert, 19,7, FFMI").assertExists()
        compose.onNodeWithContentDescription("Wilks · 1994, 68,3 Punkte").assertExists()
        compose.onNodeWithContentDescription("DOTS · 2019, 69,0 Punkte").assertExists()
    }

    @Test
    fun outOfRangeValuesAreMarked() {
        compose.setContent { MakarraTheme { CalculatorCard(liftKg = null) } }

        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("25")
        fields[1].performTextInput("100")
        fields[2].performTextInput("180")
        fields[3].performTextInput("30")

        compose.onNodeWithText("Bitte die markierten Werte prüfen.").assertExists()
        compose.onNodeWithText("30–300").assertExists()
        fields[0].performTextReplacement("oops")
        compose.onNodeWithText("30–300").assertExists()
        compose.onNodeWithContentDescription("Wilks", substring = true).assertDoesNotExist()
    }

    @Test
    fun scoresNeedOnlyWeightAndLiftAndCanReturnToTheBestEstimate() {
        compose.setContent { MakarraTheme { CalculatorCard(100.0, "Bankdrücken") } }
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[1].assertTextContains("100")
        fields[0].performTextInput("80,0")
        compose.onNodeWithText("1,25 × Körpergewicht").assertExists()
        fields[1].performTextReplacement("120")
        compose.onNodeWithText("1,50 × Körpergewicht").assertExists()
        compose.onNodeWithText("e1RM übernehmen: Bestes e1RM · Bankdrücken · 100 kg").performClick()
        compose.onNodeWithContentDescription("DOTS · 2019, 69,0 Punkte").assertExists()
    }

    @Test
    fun bodyMetricsWithoutLiftAtDoubleFontScale() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                MakarraTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) { CalculatorCard(null) }
                }
            }
        }
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("100")
        fields[2].performTextInput("200")
        fields[3].performTextInput("19")
        compose
            .onNodeWithContentDescription("BMI, 25,0, CDC-Kategorien ab 20 Jahren")
            .performScrollTo()
            .assertIsDisplayed()
        fields[3].performTextReplacement("20")
        compose.onNodeWithContentDescription("BMI, 25,0, Übergewicht · CDC").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("DOTS", substring = true).assertDoesNotExist()
    }
}
