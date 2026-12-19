package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.LocalTemplateSaver
import dev.stammkneipe.makarra.ui.planning.TemplateSaver
import dev.stammkneipe.makarra.ui.planning.template
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** iOS `WorkoutDetail` placement: "Bearbeiten" in the bar, "Mehr" menu with share, template, delete. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class WorkoutDetailUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val h = Harness()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private val workout =
        StrengthSession(
            id = "s1",
            performedOn = CalendarDate("2026-12-07"),
            notes = "Push",
            exercises =
                listOf(
                    SessionExercise(
                        "e1",
                        "bench",
                        "Bench",
                        "Bankdrücken",
                        "Bankdrücken",
                        ExerciseMeasure.Reps,
                        1,
                        null,
                        null,
                        warmupSets = emptyList(),
                        sets = listOf(SetEntry("t1", 1, 8, 80.0, null, null, null, false)),
                    ),
                ),
            createdAt = "2026-12-07T10:00:00Z",
            updatedAt = "2026-12-07T12:00:00Z",
        )

    private fun show(): WorkoutEditorViewModel {
        h.api.stored = workout
        val model = WorkoutEditorViewModel(h.deps, "s1", Session.Strength(workout))
        runTest { model.load() }
        val saver =
            TemplateSaver { _, title -> Call.Ok(template("tpl", title)) }
        compose.setContent {
            MakarraTheme {
                CompositionLocalProvider(LocalTemplateSaver provides saver) {
                    val state by model.state.collectAsState()
                    WorkoutDetailScreen(state, model, DetailContext(CalendarDate("2026-12-08"), null, {}, {}))
                }
            }
        }
        return model
    }

    @Test
    fun theMoreMenuOffersShareTemplateAndDeleteInTheIosOrder() {
        show()
        compose.onNodeWithText("bearbeitet am", substring = true).assertExists()
        compose.onNodeWithContentDescription("Mehr").performClick()
        compose.onNodeWithText("Foto teilen").assertExists()
        // The name dialog itself is SaveAsTemplateDialogTest's; its blinking text field never idles here.
        compose.onNodeWithText("Als Vorlage speichern").assertExists()
        compose.onNodeWithText("Löschen").assertExists()
    }

    @Test
    fun deleteAsksFirstThenDeletes() {
        val model = show()
        compose.onNodeWithContentDescription("Mehr").performClick()
        compose.onNodeWithText("Löschen").performClick()
        compose.onNodeWithText("Training löschen?").assertExists()
        compose.onNodeWithText("Löschen").performClick()
        compose.waitForIdle()
        assertEquals(true, model.state.value.deleted)
        assertEquals(true, h.api.calls.contains("deleteSession s1"))
    }

    @Test
    fun editModeShowsTheEditControls() {
        val model = show()
        compose.onNodeWithText("Bearbeiten").performClick()
        compose.waitForIdle()
        assertEquals(true, model.state.value.editing)
        compose.onNodeWithText("Fertig").assertExists()
        compose.onNodeWithText("Satz hinzufügen").assertExists()
        compose.onNodeWithText("Übung hinzufügen").assertExists()
        compose.onNodeWithContentDescription("Bankdrücken entfernen").assertExists()
    }
}
