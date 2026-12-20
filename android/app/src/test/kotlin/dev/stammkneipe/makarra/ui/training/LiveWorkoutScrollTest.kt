package dev.stammkneipe.makarra.ui.training

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.RecordingEffects
import dev.stammkneipe.makarra.training.exercise
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * Issue #274: editing a set of an exercise below the fold must keep the list where it was. The
 * live list is keyed by exercise id, so a weight edit recomposes the card instead of rebuilding
 * the LazyColumn.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class LiveWorkoutScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private val reducer = DefaultWorkoutReducer()
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val today = CalendarDate("2026-12-08")

    /** Eight exercises, each with the three starter sets, so the last one starts below the fold. */
    private fun model(): LiveWorkoutViewModel {
        var draft = reducer.free(today, "app-test", "Test", clock())
        repeat(8) { index -> draft = reducer.addExercise(draft, exercise("Übung ${index + 1}")) }
        return LiveWorkoutViewModel(MemoryDraftStore(draft), reducer, clock, RecordingEffects())
    }

    @Test
    fun tabsHideOnScrollDownAndReturnOnScrollUp() {
        val kraft = kraftTab(model(), { today }, ExerciseSources())
        compose.setContent {
            MakarraTheme { MakarraNav(screens = mapOf(AppDestination.Today to kraft)) }
        }
        val list = compose.onNode(hasScrollAction())
        compose.onNodeWithText("Fortschritt").assertIsDisplayed()
        list.performTouchInput { swipeUp() }
        compose.onNodeWithText("Fortschritt").assertDoesNotExist()
        list.performTouchInput { swipeDown() }
        compose.onNodeWithText("Fortschritt").assertIsDisplayed()
    }

    @Test
    fun editingASetBelowTheFoldKeepsItsExerciseInPlace() {
        val model = model()
        compose.setContent {
            MakarraTheme {
                KraftScreen(model, today = { today }, onAddExercise = {})
            }
        }
        compose.waitForIdle()

        val last = "Übung 8"
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText(last))
        val weight = compose.onAllNodesWithText("Körper").onLast()
        weight.performScrollTo()
        compose.onNodeWithText(last).assertIsDisplayed()
        val before = list.firstVisibleItemValue()

        // Open the weight adjuster on the last card, then edit without losing the scroll anchor.
        weight.performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("1 kg mehr").onLast().performClick()
        compose.waitForIdle()

        assertEquals(before, list.firstVisibleItemValue(), 0.01f)
        compose.onNodeWithText(last).assertIsDisplayed()
    }

    /** The LazyColumn's first visible item as index plus fraction, from its scroll semantics. */
    private fun SemanticsNodeInteraction.firstVisibleItemValue(): Float =
        fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
}
