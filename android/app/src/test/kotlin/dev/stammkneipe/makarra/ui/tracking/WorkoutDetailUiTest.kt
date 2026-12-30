package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionChange
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetPatch
import dev.stammkneipe.makarra.model.SetType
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
import kotlin.test.assertTrue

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

    private fun show(
        workout: StrengthSession = this.workout,
        onAdd: () -> Unit = {},
    ): WorkoutEditorViewModel {
        h.api.stored = workout
        val model = WorkoutEditorViewModel(h.deps, "s1", Session.Strength(workout))
        runTest { model.load() }
        val saver =
            TemplateSaver { _, title -> Call.Ok(template("tpl", title)) }
        compose.setContent {
            MakarraTheme {
                CompositionLocalProvider(LocalTemplateSaver provides saver) {
                    val state by model.state.collectAsState()
                    WorkoutDetailScreen(state, model, DetailContext(CalendarDate("2026-12-08"), null, onAdd, {}))
                }
            }
        }
        return model
    }

    @Test
    fun unavailableWorkoutShowsLoadingThenGoneWithoutEditorActions() {
        val model = WorkoutEditorViewModel(h.deps, "missing")
        h.api.editReply = { throw ApiFailure.NotFound(ErrorBody(ErrorCode.NotFound, "Missing", null)) }
        compose.setContent {
            MakarraTheme {
                val state by model.state.collectAsState()
                WorkoutDetailScreen(state, model, DetailContext(CalendarDate("2026-12-08"), null, {}, {}))
            }
        }
        val loading = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        compose.onNode(loading).assertExists()
        compose.onNodeWithText("Diese Einheit ist nicht mehr da.").assertDoesNotExist()
        runTest { model.load() }
        compose.onNode(loading).assertDoesNotExist()
        compose.onNodeWithText("Diese Einheit ist nicht mehr da.").assertExists()
        compose.onNodeWithText("Bearbeiten").assertDoesNotExist()
        compose.onNodeWithContentDescription("Mehr").assertDoesNotExist()
    }

    @Test
    fun refusedAddKeepsStoredSetsAndCanBeDismissed() {
        val entry = workout.exercises.single()
        val sets = List(8) { entry.sets.single().copy(id = "s$it", setNumber = it + 1) }
        show(workout.copy(exercises = listOf(entry.copy(sets = sets))))
        h.api.editReply = { throw offline() }
        compose.onNodeWithText("Bearbeiten").performClick()
        compose.onNodeWithText("Satz hinzufügen").performScrollTo().performClick()
        val failure = compose.onNodeWithText("Der Server ist nicht erreichbar.", substring = true)
        failure.assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()
        failure.assertDoesNotExist()
        compose.onNodeWithText("Satz 8").assertExists()
        compose.onNodeWithText("Satz 9").assertDoesNotExist()
        assertTrue(h.outbox.entries.isEmpty())
    }

    @Test
    fun savedSetAnnouncesItsOwnLabelValuesAndEffortTogether() {
        val bench = workout.exercises.single()
        val set = bench.sets.single()
        val recorded =
            bench.copy(
                notes = "Schultern tief",
                warmupSets = listOf(set.copy(id = "warmup", weightKg = 20.0, warmup = true)),
                sets = listOf(set.copy(weightKg = 81.25, setType = SetType.Drop, rpe = 8.5)),
            )
        show(workout.copy(exercises = listOf(recorded)))

        compose.onNodeWithText("1 Übung · 2 Sätze").assertExists()
        compose.onNodeWithText("Schultern tief").assertExists()
        val done = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Erledigt")
        compose.onNode(done and hasText("Aufwärmen 1") and hasText("20 kg")).assertExists()
        compose
            .onNode(
                done and hasText("Satz 1") and hasText("8 WH") and hasText("81,25 kg") and hasText("Drop · RPE 8.5"),
            ).assertExists()
    }

    @Test
    fun holdsAndIntervalsKeepTheirOwnUnits() {
        val entry = workout.exercises.single()
        val hold = entry.sets.single().copy(durationS = 45, weightKg = 5.0)
        val interval = hold.copy(id = "interval", durationS = 120, distanceM = 400, level = 6, weightKg = 0.0)
        show(
            workout.copy(
                exercises =
                    listOf(
                        entry.copy(exerciseMeasure = ExerciseMeasure.Time, sets = listOf(hold)),
                        entry.copy(id = "row", exerciseDisplayName = "Rudern", sets = listOf(interval)),
                    ),
            ),
        )

        compose.onNode(hasText("Satz 1") and hasText("45 s") and hasText("5 kg")).assertExists()
        compose
            .onNode(hasText("Intervall 1") and hasText("2:00") and hasText("Stufe 6") and hasText("400 m"))
            .assertExists()
        compose.onNodeWithText("8 WH").assertDoesNotExist()
    }

    @Test
    fun finishingEditsCommitsFocusedWeightAndKeepsNotes() {
        show()
        compose.onNodeWithText("Bearbeiten").performClick()
        compose.onNodeWithText("Push").performClick().performTextReplacement("Schulter stabil")
        compose
            .onNodeWithContentDescription("Gewicht Satz 1 in Kilogramm")
            .performClick()
            .performTextReplacement("82,25")
        compose.onNodeWithText("Fertig").performClick()

        compose.onNodeWithText("Schulter stabil").assertExists()
        compose.onNodeWithText("82,25 kg").assertExists()
        assertEquals(SessionChange.Notes("Schulter stabil"), h.api.sessionChanges.single())
        assertEquals(listOf("t1" to SetPatch(weightKg = 82.25)), h.api.setPatches)
    }

    @Test
    fun offlineRepsStayVisibleWithQueuedStatusAfterDone() {
        show()
        h.api.editReply = { throw offline() }
        compose.onNodeWithText("Bearbeiten").performClick()
        compose.onNodeWithContentDescription("Mehr: Wiederholungen Satz 1").performClick()
        compose.onNodeWithText("Fertig").performClick()

        compose.onNodeWithText("Offline gespeichert.", substring = true).assertIsDisplayed()
        compose.onNode(hasText("Satz 1") and hasText("9 WH") and hasText("80 kg")).assertExists()
        assertEquals(listOf(OutboxKind.PatchSet), h.outbox.entries.map { it.kind })
    }

    @Test
    fun setActionsAndExerciseRemovalUseTheDisplayedIds() {
        var picked = false
        show(onAdd = { picked = true })
        compose.onNodeWithText("Bearbeiten").performClick()
        val swipe = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNode()
        val actions = swipe.config[SemanticsActions.CustomActions]
        assertEquals(listOf("Als Aufwärmsatz", "Satz 1 löschen"), actions.map { it.label })
        compose.runOnIdle { actions.last().action() }
        compose.onNodeWithText("Satz 1").assertDoesNotExist()
        assertTrue("deleteSet t1" in h.api.calls)
        compose.onNodeWithText("Satz hinzufügen").performClick()
        compose.onNodeWithText("Satz 1").assertExists()

        compose.onNodeWithContentDescription("Bankdrücken entfernen").performClick()
        compose.onNodeWithText("Abbrechen").performClick()
        compose.onNodeWithText("Bankdrücken").assertExists()
        compose.onNodeWithContentDescription("Bankdrücken entfernen").performClick()
        compose.onNodeWithText("Entfernen").performClick()
        compose.onNodeWithText("Bankdrücken").assertDoesNotExist()
        assertTrue("deleteSessionExercise e1" in h.api.calls)
        compose.onNodeWithText("Übung hinzufügen").performClick()
        assertTrue(picked)
        compose.onNodeWithText("Fertig").performClick()
        compose.onNodeWithText("0 Übungen · 0 Sätze").assertExists()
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
