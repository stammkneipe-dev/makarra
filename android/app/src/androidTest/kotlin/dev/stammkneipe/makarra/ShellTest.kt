package dev.stammkneipe.makarra

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** #152 on a device: the four destination labels exist in the device language, and each opens its screen. */
class ShellTest {
    @get:Rule
    val compose = createComposeRule()

    private val titles =
        InstrumentationRegistry.getInstrumentation().targetContext.let { context ->
            AppDestination.entries.map { context.getString(it.title) }
        }

    @Test
    fun theFourLabelsExistAndOpenTheirScreens() {
        compose.setContent { MakarraTheme { MakarraNav() } }

        titles.forEach { title -> compose.onAllNodesWithText(title)[0].assertExists() }
        titles.drop(1).forEach { title ->
            compose.onNodeWithText(title).performClick()
            compose.waitForIdle()
            assertEquals(2, compose.onAllNodesWithText(title).fetchSemanticsNodes().size, title)
        }
    }
}
