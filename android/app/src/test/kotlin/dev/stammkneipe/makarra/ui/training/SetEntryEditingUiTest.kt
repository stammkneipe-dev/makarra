package dev.stammkneipe.makarra.ui.training

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.RecordingEffects
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.training.exercise
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

/**
 * Direct entry keeps the typed text as the source of truth: backspace deletes, a correction in the
 * middle stays where it was typed, and every character the parser keeps is visible in the field.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class SetEntryEditingUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val reducer = DefaultWorkoutReducer()
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val today = CalendarDate("2026-12-08")
    private val bank = exercise("bank").copy(displayName = "Bankdrücken")

    private fun draft(): WorkoutDraft = reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), bank)

    private fun show(): LiveWorkoutViewModel {
        val model =
            LiveWorkoutViewModel(
                MemoryDraftStore(draft()),
                reducer,
                clock,
                RecordingEffects(),
                TrainingPrefs.Defaults,
                finisher = null,
            )
        compose.setContent {
            MakarraTheme { KraftScreen(model, today = { today }, onAddExercise = {}) }
        }
        compose.waitForIdle()
        return model
    }

    private fun active(model: LiveWorkoutViewModel) = assertIs<LiveState.Active>(model.state.value).draft

    private fun openReps() = compose.onAllNodesWithText("8×").onFirst().performClick()

    private fun openWeight() = compose.onAllNodesWithText("Körper").onFirst().performClick()

    private fun textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose
            .onNodeWithContentDescription("Gewicht in kg")
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(results)
        return results.single()
    }

    @Test
    fun repsBackspaceDeletesInsteadOfReplacing() {
        val model = show()
        openReps()
        val field = compose.onNodeWithContentDescription("Wiederholungen")
        field.performTextInput("12")
        compose.waitForIdle()
        assertEquals(12, active(model).exercises[0].sets[0].reps)

        field.performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()
        field.assertTextContains("1", substring = true)
        assertEquals(1, active(model).exercises[0].sets[0].reps)
    }

    @Test
    fun weightBackspaceNeverInventsAZero() {
        val model = show()
        openWeight()
        val field = compose.onNodeWithContentDescription("Gewicht in kg")
        field.performTextInput("10")
        compose.waitForIdle()
        assertEquals(10.0, active(model).exercises[0].sets[0].weightKg)

        field.performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()
        field.assertTextContains("1", substring = true)
        assertEquals(1.0, active(model).exercises[0].sets[0].weightKg)

        field.performTextInput("5")
        compose.waitForIdle()
        field.assertTextContains("15", substring = true)
        assertEquals(15.0, active(model).exercises[0].sets[0].weightKg)
    }

    @Test
    fun theWholeWeightIsVisible() {
        show()
        openWeight()
        compose.onNodeWithContentDescription("Gewicht in kg").performTextInput("123456")
        compose.waitForIdle()
        val layout = textLayout()
        assertFalse(layout.didOverflowWidth, "text wider than the field: ${layout.layoutInput.text}")
    }

    @Test
    fun filteringKeepsTheComposingRegion() {
        // Gboard composes while typing: the field keeps that range, clamped to the filtered text,
        // or the IME's next backspace re-commits stale digits instead of deleting.
        val typed = TextFieldValue("12a", TextRange(2, 2), TextRange(0, 2))
        val kept = filtered(SetValue.Reps, TextFieldValue(""), typed)
        assertEquals("12", kept.text)
        assertEquals(TextRange(0, 2), kept.composition)

        val overlong = TextFieldValue("1234", TextRange(4, 4), TextRange(2, 4))
        val cut = filtered(SetValue.Reps, TextFieldValue(""), overlong)
        assertEquals("123", cut.text)
        assertEquals(TextRange(2, 3), cut.composition)
    }

    @Test
    fun correctingAMiddleDigitKeepsTheCursorThere() {
        val model = show()
        openWeight()
        val field = compose.onNodeWithContentDescription("Gewicht in kg")
        field.performTextInput("12")
        compose.waitForIdle()
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(1, 1, false) }
        field.performTextInput("0")
        compose.waitForIdle()
        // The zero lands where the cursor is, not at the end.
        field.assertTextContains("102", substring = true)
        assertEquals(102.0, active(model).exercises[0].sets[0].weightKg)
    }

    @Test
    fun aKeystrokePastTheShapeLimitIsIgnoredAndKeepsTheCursor() {
        show()
        openWeight()
        val field = compose.onNodeWithContentDescription("Gewicht in kg")
        field.performTextInput("1234")
        compose.waitForIdle()
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(1, 1, false) }
        field.performTextInput("5")
        compose.waitForIdle()
        // The fifth whole digit is dropped: the text and the cursor stay where they were.
        field.assertTextContains("1234", substring = true)
        assertEquals(
            TextRange(1, 1),
            field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange],
        )
    }

    @Test
    fun theWeightKeepsFourWholeDigitsAndTwoDecimals() {
        show()
        openWeight()
        val field = compose.onNodeWithContentDescription("Gewicht in kg")
        field.performTextInput("123456")
        compose.waitForIdle()
        field.assertTextContains("1234", substring = true)

        field.performTextInput(",567")
        compose.waitForIdle()
        field.assertTextContains("1234,56", substring = true)
    }

    @Test
    fun theRepsKeepsThreeDigits() {
        show()
        openReps()
        val field = compose.onNodeWithContentDescription("Wiederholungen")
        field.performTextInput("12")
        field.performTextInput("3")
        field.performTextInput("4")
        compose.waitForIdle()
        field.assertTextContains("123", substring = true)
    }

    @Test
    fun rapidTypingKeepsEveryDigit() {
        val model = show()
        openWeight()
        val field = compose.onNodeWithContentDescription("Gewicht in kg")
        field.performTextInput("6")
        field.performTextInput("2")
        field.performTextInput(",5")
        compose.waitForIdle()
        assertEquals(62.5, active(model).exercises[0].sets[0].weightKg)
    }

    @Test
    fun weightKeepsNoDigitsBehindTheVisibleText() {
        val model = show()
        openWeight()
        val field = compose.onNodeWithContentDescription("Gewicht in kg")
        // Six characters are the most the parser keeps; one backspace per character clears them all.
        field.performTextInput("123456")
        compose.waitForIdle()
        repeat(6) {
            field.performKeyInput { pressKey(Key.Backspace) }
            compose.waitForIdle()
        }
        field.assertTextContains("Körper", substring = true)
        assertEquals(null, active(model).exercises[0].sets[0].weightKg)
    }
}
