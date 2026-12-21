package dev.stammkneipe.makarra.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The range editor keeps what was typed: deleting a zero must not bring it back. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class RangeEditorUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun deletingTheDecimalZeroKeepsTheTypedText() {
        var value by mutableStateOf(20.0)
        compose.setContent { MakarraTheme { KgField("Von", value) { value = it } } }
        val from = compose.onNode(hasSetTextAction() and hasText("Von"))
        from.performClick()
        compose.waitForIdle()
        from.performSemanticsAction(SemanticsActions.SetSelection) { it(2, 2, false) }
        from.performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()
        // "20" -> "2"; the parsed 2.0 is stored, but the field shows what was typed.
        from.performTextInput("5")
        compose.waitForIdle()
        from.assertTextContains("25", substring = true)
    }
}
