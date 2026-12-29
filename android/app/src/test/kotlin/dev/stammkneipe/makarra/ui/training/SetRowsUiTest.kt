package dev.stammkneipe.makarra.ui.training

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The live set row's effort line: RPE starts at 1 and clears below it, RIR stays on the same line
 * through half steps, and an open set can be removed while the last one stays.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class SetRowsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val reducer = DefaultWorkoutReducer()
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val today = CalendarDate("2026-12-08")

    private fun draft(sets: Int = 1): WorkoutDraft {
        val started = reducer.free(today, "app-test", "Test", clock())
        val withExercise = reducer.addExercise(started, exercise("bank"))
        return (1 until sets).fold(withExercise) { draft, _ -> reducer.addWorkSet(draft, draft.exercises[0].id) }
    }

    private fun show(start: WorkoutDraft): LiveWorkoutViewModel {
        val model =
            LiveWorkoutViewModel(MemoryDraftStore(start), reducer, clock, RecordingEffects(), TrainingPrefs.Defaults)
        compose.setContent { MakarraTheme { KraftScreen(model, today = { today }, onAddExercise = {}) } }
        compose.waitForIdle()
        return model
    }

    private fun active(model: LiveWorkoutViewModel) = assertIs<LiveState.Active>(model.state.value).draft

    private fun openEffort() {
        compose.onAllNodesWithContentDescription("Satzoptionen").onFirst().performClick()
        compose.waitForIdle()
    }

    @Test
    fun completionCountTracksCheckingAndReopeningASet() {
        show(draft(2))
        compose.onNodeWithText("Sätze: 0/2").assertIsDisplayed()
        val first = compose.onNodeWithContentDescription("Satz 1 erledigt")
        first.performClick()
        compose.onNodeWithText("Sätze: 1/2").assertIsDisplayed()
        first.performClick()
        compose.onNodeWithText("Sätze: 0/2").assertIsDisplayed()
    }

    @Test
    fun rpeStartsAtOneClearsBelowItAndKeepsRirBesideIt() {
        show(draft())
        openEffort()

        compose.onNodeWithContentDescription("RPE höher").performClick()
        compose.onNodeWithText("RPE 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("RPE höher").performClick()
        compose.onNodeWithText("RPE 1.5").assertIsDisplayed()

        // Half a step widens the value; RIR must stay on the same line instead of wrapping below.
        val rpe = compose.onNodeWithText("RPE 1.5").fetchSemanticsNode().boundsInRoot
        val rir = compose.onNodeWithText("RIR").fetchSemanticsNode().boundsInRoot
        assertTrue(abs(rpe.center.y - rir.center.y) < 2f, "RPE ${rpe.center} RIR ${rir.center}")

        compose.onNodeWithContentDescription("RPE niedriger").performClick()
        compose.onNodeWithText("RPE 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("RPE niedriger").performClick()
        compose.onNodeWithText("RPE").assertIsDisplayed()
    }

    @Test
    fun removeDropsOpenSetsButNotTheLastOne() {
        val model = show(draft(sets = 3))
        // The adjuster acts on the first set; removing that set closes it.
        compose.onAllNodesWithText("8×").onFirst().performClick()
        compose.onNodeWithContentDescription("Wiederholungen").assertIsDisplayed()
        openEffort()
        compose.onNodeWithText("Satz entfernen").performClick()
        compose.waitForIdle()
        assertEquals(2, active(model).exercises[0].sets.size)
        compose.onAllNodesWithContentDescription("Wiederholungen").assertCountEquals(0)

        openEffort()
        compose.onNodeWithText("Satz entfernen").performClick()
        compose.waitForIdle()
        assertEquals(1, active(model).exercises[0].sets.size)

        // The last set of the exercise keeps its options but offers no removal.
        openEffort()
        compose.onAllNodesWithText("Satz entfernen").assertCountEquals(0)
    }
}
