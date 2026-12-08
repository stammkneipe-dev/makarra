package dev.stammkneipe.makarra

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** #152 acceptance: the four German titles with the locale `de`. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de")
class ShellLabelsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theBarShowsTheFourGermanTitles() {
        compose.setContent { MakarraTheme { MakarraNav() } }

        listOf("Kraft", "Tracking", "Verlauf", "Einstellungen").forEach { title ->
            compose.onAllNodesWithText(title).fetchSemanticsNodes().let { nodes ->
                // The bar label, plus the top bar title on the open screen.
                assertEquals(if (title == "Kraft") 2 else 1, nodes.size, title)
            }
        }
    }

    @Test
    fun tappingADestinationOpensItsScreen() {
        compose.setContent { MakarraTheme { MakarraNav() } }

        compose.onNodeWithText("Verlauf").performClick()

        assertEquals(2, compose.onAllNodesWithText("Verlauf").fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("Kraft").fetchSemanticsNodes().size)
    }

    @Test
    @Config(qualifiers = "en")
    fun englishTitles() {
        compose.setContent { MakarraTheme { MakarraNav() } }

        listOf("Strength", "Tracking", "History", "Settings").forEach {
            compose.onAllNodesWithText(it)[0].assertExists()
        }
    }

    @Test
    @Config(qualifiers = "es")
    fun spanishTitles() {
        compose.setContent { MakarraTheme { MakarraNav() } }

        listOf("Fuerza", "Seguimiento", "Historial", "Ajustes").forEach {
            compose.onAllNodesWithText(it)[0].assertExists()
        }
    }
}
