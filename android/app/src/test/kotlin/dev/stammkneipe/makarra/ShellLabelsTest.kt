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

        listOf("Heute", "Plan", "Coach", "Fortschritt").forEach { title ->
            compose.onAllNodesWithText(title).fetchSemanticsNodes().let { nodes ->
                // The bar label, plus the top bar title on the open screen.
                assertEquals(if (title == "Heute") 2 else 1, nodes.size, title)
            }
        }
    }

    @Test
    fun tappingADestinationOpensItsScreen() {
        compose.setContent { MakarraTheme { MakarraNav() } }

        compose.onNodeWithText("Fortschritt").performClick()

        assertEquals(2, compose.onAllNodesWithText("Fortschritt").fetchSemanticsNodes().size)
    }

    @Test
    @Config(qualifiers = "en")
    fun englishTitles() {
        compose.setContent { MakarraTheme { MakarraNav() } }

        listOf("Today", "Plan", "Coach", "Progress").forEach {
            compose.onAllNodesWithText(it)[0].assertExists()
        }
    }

    @Test
    @Config(qualifiers = "es")
    fun spanishTitles() {
        compose.setContent { MakarraTheme { MakarraNav() } }

        listOf("Hoy", "Plan", "Coach", "Progreso").forEach {
            compose.onAllNodesWithText(it)[0].assertExists()
        }
    }
}
