package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.programs.ComposerState
import dev.stammkneipe.makarra.ui.programs.ProgramComposerScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w360dp-h820dp")
class PlanEditorUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val bench = plan("a", "2026-12-08").exercises.single().asEditable()

    @Test
    fun planSteppersChangeEveryWorkSetAtLargeType() {
        val draft = mutableStateOf(PlanDraft.of(PlanSource.Fresh, "Push", listOf(bench)))
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MakarraTheme {
                    PlanExerciseEditRow(0, draft.value.exercises.single(), 1) { edit ->
                        draft.value = edit(draft.value)
                    }
                }
            }
        }

        compose.onNodeWithContentDescription("Mehr: 1 Satz, Bankdrücken").performClick()
        compose.onNodeWithContentDescription("Mehr: 8 Wiederholungen, Bankdrücken").performClick()
        compose.onNodeWithContentDescription("Weniger: 60 kg, Bankdrücken").performClick()

        compose.onNodeWithText("2 Sätze").assertExists()
        assertEquals(
            listOf(9, 9),
            draft.value.exercises
                .single()
                .sets
                .map { it.reps },
        )
        assertEquals(
            listOf(57.5, 57.5),
            draft.value.exercises
                .single()
                .sets
                .map { it.weightKg },
        )
    }

    @Test
    fun templateSetControlsAddressOnlyTheNamedSet() {
        val initial = TemplateEditorState.create().copy(title = "Push", exercises = listOf(bench))
        val model = TemplateEditorViewModel(initial, PlanningFakeApi())
        val actions = TemplateEditorActions(model) {}
        compose.setContent {
            MakarraTheme { TemplateEditorScreen(model.state.collectAsState().value, actions) {} }
        }

        compose.onNodeWithText("1 Satz").performScrollTo().assertExists()
        compose.onNodeWithText("Satz hinzufügen").performScrollTo().performClick()
        compose
            .onNodeWithContentDescription("Mehr: 8 Wiederholungen, Bankdrücken, Satz 2")
            .performScrollTo()
            .performClick()

        assertEquals(
            listOf(8, 9),
            model.state.value.exercises
                .single()
                .sets
                .map { it.reps },
        )
        compose.onNodeWithContentDescription("Bankdrücken, Satz 1 entfernen").performScrollTo().performClick()
        assertEquals(
            9,
            model.state.value.exercises
                .single()
                .sets
                .single()
                .reps,
        )
    }

    @Test
    fun lighterWeekLabelTogglesTheProgramWeekPicker() {
        val state = mutableStateOf(ComposerState())
        compose.setContent {
            MakarraTheme {
                ProgramComposerScreen(
                    state = state.value,
                    onEdit = { change -> state.value = state.value.copy(draft = change(state.value.draft)) },
                    onSave = {},
                    onClose = {},
                )
            }
        }

        val lighter = compose.onNodeWithText("Leichtere Woche")
        val picker = compose.onNodeWithText("In Woche")
        lighter.assertIsOff().performClick().assertIsOn()
        picker.assertExists()
        lighter.performClick().assertIsOff()
        picker.assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun timingChoicesStackAndRemainExclusiveAtLargeType() {
        val options = listOf(R.string.planning_plan_today, R.string.planning_plan_date, R.string.planning_plan_weekly)
        val selected = mutableStateOf(options.first())
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MakarraTheme {
                    Box(Modifier.padding(horizontal = Dash.edge)) {
                        PlanChoices(options, selected.value, { it }) { selected.value = it }
                    }
                }
            }
        }

        val today = compose.onNodeWithText("Heute")
        val date = compose.onNodeWithText("Datum")
        val weekly = compose.onNodeWithText("Jede Woche")
        assertTrue(today.fetchSemanticsNode().boundsInRoot.bottom <= date.fetchSemanticsNode().boundsInRoot.top)
        assertTrue(date.fetchSemanticsNode().boundsInRoot.bottom <= weekly.fetchSemanticsNode().boundsInRoot.top)
        weekly.performClick().assertIsSelected()
        today.assertIsNotSelected()
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w320dp-h820dp")
    fun arabicDayNamesRemainDistinctAndTappableAtLargeType() {
        val selected = mutableStateOf(emptySet<Int>())
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MakarraTheme {
                    WeekdayChips(selected.value, { selected.value = Weekdays.toggle(selected.value, it) })
                }
            }
        }

        val locale = Locale.forLanguageTag("ar-EG")
        Weekdays.all.forEach { day ->
            compose.onNodeWithText(weekdayShort(day, locale).removeSuffix(".")).assertExists()
            compose
                .onNodeWithContentDescription(weekdayLong(day, locale))
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
                .performClick()
                .assertIsOn()
        }
        assertEquals(Weekdays.all.toSet(), selected.value)
    }
}
