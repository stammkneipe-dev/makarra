package dev.stammkneipe.makarra.ui.planning

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.ui.MakarraTheme
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** iOS SaveAsTemplatePrompt: the name form, then where the template went or why it did not. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class SaveAsTemplateDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theFormExplainsWhatIsCopiedAndTakesTheName() {
        var title by mutableStateOf("Push A")
        compose.setContent { MakarraTheme { SaveAsTemplateFields(title, saving = false, onTitle = { title = it }) } }

        compose
            .onNodeWithText(
                "Übungen, Sätze und Intervalle werden mit Wiederholungen, Gewichten und Dauer übernommen.",
            ).assertIsDisplayed()
        compose.onNodeWithText("Push A").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNode(hasSetTextAction()).performTextInput("Beine")

        assertEquals("Beine", title)
    }

    @Test
    fun aSaveSendsTheTrimmedNameToTheSession() =
        runTest {
            val sent = mutableListOf<Pair<String, String>>()
            val step =
                saveTemplate({ id, name ->
                    sent += id to name
                    Call.Ok(template("t1", name))
                }, "srv-1", "  Push A ")

            assertEquals(listOf("srv-1" to "Push A"), sent)
            assertEquals("Push A", assertIs<SaveStep.Saved>(step).template.title)
        }

    @Test
    fun aRefusalKeepsTheServerMessage() =
        runTest {
            val body = ErrorBody(ErrorCode.Validation, "The session has no logged sets.", null)
            val failure = ApiFailure.Validation(body)
            val step = saveTemplate({ _, _ -> Call.Err(failure) }, "srv-1", "Leer")
            assertEquals(failure, assertIs<SaveStep.Failed>(step).failure)
        }
}
