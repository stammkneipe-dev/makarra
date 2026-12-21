package dev.stammkneipe.makarra.ui.training

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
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
import kotlin.test.assertIs

/**
 * Direct entry in the live set bar: the keyboard saves every readable keystroke, Done only closes
 * it, unreadable text never reaches the draft, and switching sets starts from the new set.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class SetEntryUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val reducer = DefaultWorkoutReducer()
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val today = CalendarDate("2026-12-08")
    private val bank = exercise("bank").copy(displayName = "Bankdrücken")
    private val row = exercise("row").copy(displayName = "Kabelrudern")

    private fun draft(vararg names: dev.stammkneipe.makarra.model.Exercise): WorkoutDraft =
        names.fold(reducer.free(today, "app-test", "Test", clock())) { d, e -> reducer.addExercise(d, e) }

    private fun show(start: WorkoutDraft): LiveWorkoutViewModel {
        val model =
            LiveWorkoutViewModel(
                MemoryDraftStore(start),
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

    @Test
    fun typingRepsSavesAndDoneOnlyClosesTheKeyboard() {
        val model = show(draft(bank))
        compose.onAllNodesWithText("8×").onFirst().performClick()
        val field = compose.onNodeWithContentDescription("Wiederholungen")

        // The whole value is selected, so typing replaces it instead of appending.
        field.performTextInput("12")
        compose.waitForIdle()
        assertEquals(12, active(model).exercises[0].sets[0].reps)

        // Above the API bound: shown while typing, never saved.
        field.performTextClearance()
        field.performTextInput("150")
        compose.waitForIdle()
        assertEquals(12, active(model).exercises[0].sets[0].reps)

        field.performImeAction()
        compose.waitForIdle()
        assertEquals(false, active(model).exercises[0].sets[0].done)
    }

    @Test
    fun aCommaWeightRoundTripsAndClearingIsBodyweight() {
        val model = show(draft(bank))
        compose.onAllNodesWithText("Körper").onFirst().performClick()
        val field = compose.onNodeWithContentDescription("Gewicht in kg")

        field.performTextInput("62,5")
        compose.waitForIdle()
        assertEquals(62.5, active(model).exercises[0].sets[0].weightKg)
        compose.onNodeWithText("62.5 kg").assertIsDisplayed()

        // A step after typing reads the saved value, not the field's text.
        compose.onNodeWithContentDescription("1 kg mehr").performClick()
        compose.waitForIdle()
        assertEquals(63.5, active(model).exercises[0].sets[0].weightKg)
        field.assertTextContains("63.5", substring = true)

        // Clearing the field is the bodyweight choice.
        field.performClick()
        field.performTextClearance()
        compose.waitForIdle()
        assertEquals(null, active(model).exercises[0].sets[0].weightKg)

        field.performTextInput("1,25")
        compose.waitForIdle()
        assertEquals(1.25, active(model).exercises[0].sets[0].weightKg)
        compose.onNodeWithText("1.25 kg").assertIsDisplayed()
    }

    @Test
    fun switchingFromRepsToWeightWithoutDoneKeepsTheKeyboardAndTakesACommaDecimal() {
        val model = show(draft(bank))
        compose.onAllNodesWithText("8×").onFirst().performClick()
        compose.onNodeWithContentDescription("Wiederholungen").assertIsFocused().performTextInput("12")
        compose.waitForIdle()

        // The kg chip of the same set, the keyboard still open: no Done in between.
        compose.onAllNodesWithText("Körper").onFirst().performClick()
        // Two commits, as a keyboard sends them: the comma must land after 62, not before it.
        compose.onNodeWithContentDescription("Gewicht in kg").assertIsFocused().performTextInput("62")
        compose.onNodeWithContentDescription("Gewicht in kg").performTextInput(",5")
        compose.waitForIdle()

        val set = active(model).exercises[0].sets[0]
        assertEquals(12, set.reps)
        assertEquals(62.5, set.weightKg)
    }

    @Test
    fun switchingFromWeightToRepsWithoutDoneReplacesTheWholeValue() {
        val model = show(draft(bank))
        compose.onAllNodesWithText("Körper").onFirst().performClick()
        compose.onNodeWithContentDescription("Gewicht in kg").performTextInput("62,5")
        compose.waitForIdle()

        compose.onAllNodesWithText("8×").onFirst().performClick()
        compose.onNodeWithContentDescription("Wiederholungen").assertIsFocused().performTextInput("5")
        compose.waitForIdle()

        val set = active(model).exercises[0].sets[0]
        assertEquals(5, set.reps)
        assertEquals(62.5, set.weightKg)
    }

    @Test
    fun switchingSetsWithoutDoneKeepsEachSetsValue() {
        val model = show(draft(bank, row))
        compose.onAllNodesWithText("Körper").onFirst().performClick()
        compose.onNodeWithContentDescription("Gewicht in kg").performTextInput("62,5")
        compose.waitForIdle()

        compose.onAllNodesWithText("8×").onLast().performClick()
        compose.onNodeWithContentDescription("Wiederholungen").assertIsFocused().performTextInput("5")
        compose.waitForIdle()

        val exercises = active(model).exercises
        assertEquals(62.5, exercises[0].sets[0].weightKg)
        assertEquals(5, exercises[1].sets[0].reps)
        assertEquals(null, exercises[1].sets[0].weightKg)
    }

    @Test
    fun tappingTheSameChipAfterDoneOpensTheKeyboardAgain() {
        show(draft(bank))
        compose.onAllNodesWithText("8×").onFirst().performClick()
        compose.onNodeWithContentDescription("Wiederholungen").performImeAction()
        compose.onNodeWithContentDescription("Wiederholungen").assertIsNotFocused()

        compose.onAllNodesWithText("8×").onFirst().performClick()
        compose.onNodeWithContentDescription("Wiederholungen").assertIsFocused()
    }

    @Test
    fun switchingSetsStartsFromTheNewSetAndLeavesTheOldOneAlone() {
        val model = show(draft(bank, row))
        compose.onAllNodesWithText("Körper").onFirst().performClick()
        compose.onNodeWithContentDescription("Gewicht in kg").performTextInput("62,5")
        compose.waitForIdle()

        compose.onAllNodesWithText("8×").onLast().performClick()
        val reps = compose.onNodeWithContentDescription("Wiederholungen")
        reps.performTextClearance()
        reps.performTextInput("5")
        compose.waitForIdle()

        val exercises = active(model).exercises
        assertEquals(62.5, exercises[0].sets[0].weightKg)
        assertEquals(null, exercises[1].sets[0].weightKg)
        assertEquals(5, exercises[1].sets[0].reps)
    }
}
