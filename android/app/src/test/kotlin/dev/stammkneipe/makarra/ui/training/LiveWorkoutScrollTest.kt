package dev.stammkneipe.makarra.ui.training

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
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
import org.junit.Assert.assertTrue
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
        // Open the weight adjuster on the last card; revealing the edited row may scroll once.
        weight.performClick()
        compose.waitForIdle()
        val before = list.firstVisibleItemValue()

        // Then editing must not move the list again.
        compose.onAllNodesWithContentDescription("1 kg mehr").onLast().performClick()
        compose.waitForIdle()

        assertEquals(before, list.firstVisibleItemValue(), 0.01f)
        compose.onNodeWithText(last).assertIsDisplayed()
    }

    /**
     * A card taller than the space left above the editing bar: the tapped set is a late one, so
     * aligning the card's top would hide exactly the row being edited.
     */
    @Test
    @Config(qualifiers = "de-w411dp-h640dp")
    fun aLateSetOfATallCardStaysAboveTheEditingBar() {
        var draft = reducer.free(today, "app-test", "Test", clock())
        draft = reducer.addExercise(draft, exercise("Bankdrücken"))
        val id = draft.exercises[0].id
        repeat(10) { draft = reducer.addWorkSet(draft, id) }
        // The later sets are done, so the last open one has content below it and the list is not
        // pinned to its end when the bar opens.
        draft =
            draft.copy(
                exercises =
                    draft.exercises.map { exercise ->
                        if (exercise.id != id) {
                            exercise
                        } else {
                            exercise.copy(
                                sets =
                                    exercise.sets.mapIndexed { index, set ->
                                        if (index >= 9) set.copy(done = true) else set
                                    },
                            )
                        }
                    },
            )
        val model = LiveWorkoutViewModel(MemoryDraftStore(draft), reducer, clock, RecordingEffects())
        compose.setContent {
            MakarraTheme { KraftScreen(model, today = { today }, onAddExercise = {}) }
        }
        compose.waitForIdle()

        // The weight chip of a set row, not the bar's text field: the field clicks too, but is no
        // child of the lazy list.
        val chip = hasText("Körper") and hasClickAction() and hasAnyAncestor(hasScrollToIndexAction())
        val weight = compose.onAllNodes(chip).onLast()
        weight.performScrollTo()
        val fullHeight = weight.fetchSemanticsNode().boundsInRoot.height
        weight.performClick()
        compose.waitForIdle()

        // The row that was tapped stays fully inside the list, above the bar. A row pushed under the
        // bar is clipped, so its bounds are shorter than the whole chip.
        val listBounds = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        val rowBounds =
            compose
                .onAllNodes(chip)
                .onLast()
                .fetchSemanticsNode()
                .boundsInRoot
        val inside = rowBounds.top >= listBounds.top && rowBounds.bottom <= listBounds.bottom
        assertTrue("row $rowBounds not inside list $listBounds", inside)
        assertEquals("row $rowBounds clipped", fullHeight, rowBounds.height, 0.01f)
        compose.onNodeWithContentDescription("Gewicht in kg").assertIsDisplayed()
    }

    /** The LazyColumn's first visible item as index plus fraction, from its scroll semantics. */
    private fun SemanticsNodeInteraction.firstVisibleItemValue(): Float =
        fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
}
