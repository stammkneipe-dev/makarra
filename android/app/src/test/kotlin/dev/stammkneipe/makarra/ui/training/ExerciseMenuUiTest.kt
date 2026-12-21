package dev.stammkneipe.makarra.ui.training

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.RecordingEffects
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.training.exercise
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.exercises.CatalogFakeApi
import dev.stammkneipe.makarra.ui.exercises.MachineSettingsDeps
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The live exercise menu's iOS-parity actions and the set-row options. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class ExerciseMenuUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val reducer = DefaultWorkoutReducer()
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val today = CalendarDate("2026-12-08")
    private val bank = exercise("bank").copy(displayName = "Bankdrücken")
    private val row = exercise("row").copy(displayName = "Kabelrudern")

    private fun model(draft: WorkoutDraft) =
        LiveWorkoutViewModel(MemoryDraftStore(draft), reducer, clock, RecordingEffects(), TrainingPrefs.Defaults)

    private fun twoExerciseDraft(): WorkoutDraft =
        reducer
            .addExercise(reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), bank), row)

    private fun show(
        draft: WorkoutDraft,
        sources: ExerciseSources = ExerciseSources(),
    ): LiveWorkoutViewModel {
        val model = model(draft)
        compose.setContent {
            MakarraTheme {
                KraftScreen(model, today = { today }, onAddExercise = {}, sources = sources)
            }
        }
        compose.waitForIdle()
        return model
    }

    private fun openMenu(name: String) {
        compose.onNodeWithContentDescription("Aktionen für $name").performClick()
    }

    private fun active(model: LiveWorkoutViewModel) = assertNotNull((model.state.value as? LiveState.Active)?.draft)

    @Test
    fun addWorkSetAndWarmupSetGoThroughTheMenu() {
        val model = show(twoExerciseDraft())

        openMenu("Bankdrücken")
        compose.onNodeWithText("Satz hinzufügen").performClick()
        compose.waitForIdle()
        assertEquals(2, active(model).exercises[0].sets.count { !it.warmup })

        openMenu("Bankdrücken")
        compose.onNodeWithText("Aufwärmsatz hinzufügen").performClick()
        compose.waitForIdle()
        val sets = active(model).exercises[0].sets
        assertEquals(1, sets.count { it.warmup })
        assertTrue(sets.first().warmup)
    }

    @Test
    fun changeRestOpensTheDialogAndSavesTheSteppedRest() {
        val model = show(twoExerciseDraft())

        openMenu("Bankdrücken")
        compose.onNodeWithText("Pause ändern").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pause erhöhen").performClick()
        compose.onNodeWithText("Fertig").performClick()
        compose.waitForIdle()

        val rest =
            active(model)
                .exercises[0]
                .sets
                .first { !it.warmup }
                .restSeconds
        assertEquals(135, rest)
    }

    @Test
    fun moveDownAndOrderDialogReorderTheExercises() {
        val model = show(twoExerciseDraft())

        openMenu("Bankdrücken")
        compose.onNodeWithText("Nach unten").performClick()
        compose.waitForIdle()
        assertEquals(listOf("row", "bank"), active(model).exercises.map { it.exerciseId })

        compose.onNodeWithContentDescription("Trainingsoptionen").performClick()
        compose.onNodeWithText("Reihenfolge").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Ein Supersatz bewegt sich als Ganzes.").assertExists()
        compose.onNodeWithContentDescription("Bankdrücken nach oben").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Fertig").performClick()
        compose.waitForIdle()

        assertEquals(listOf("bank", "row"), active(model).exercises.map { it.exerciseId })
    }

    @Test
    fun rememberSettingsOpensTheMachineSettingsEditorAndSaves() {
        val api = CatalogFakeApi().apply { settingsReply = { listOf(ExerciseSetting("Sitz", "4")) } }
        val sources = ExerciseSources(settings = MachineSettingsDeps(api) {})
        show(twoExerciseDraft(), sources)

        openMenu("Bankdrücken")
        compose.onNodeWithText("Einstellungen merken").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Sitz").assertExists()
        compose.onNodeWithText("4").assertExists()
        compose.onNodeWithText("Sichern").performClick()
        compose.waitForIdle()

        assertEquals(listOf(ExerciseSetting("Sitz", "4")), api.sentSettings.last())
    }

    @Test
    fun setOptionsCopyPreviousAndToggleWarmup() {
        val base = reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), bank)
        val bench = base.exercises[0]
        val first = bench.sets[0]
        val editedFirst =
            reducer
                .reduce(
                    base,
                    dev.stammkneipe.makarra.model.WorkoutCommand
                        .EditSet(bench.id, first.id, 5, 40.0),
                    clock(),
                ).draft
        val withSecond = reducer.addWorkSet(editedFirst, bench.id)
        val doneFirst =
            reducer
                .reduce(
                    withSecond,
                    dev.stammkneipe.makarra.model.WorkoutCommand
                        .ToggleSet(bench.id, first.id),
                    clock(),
                ).draft
        val last = doneFirst.exercises[0].sets.last()
        val draft =
            reducer
                .reduce(
                    doneFirst,
                    dev.stammkneipe.makarra.model.WorkoutCommand
                        .EditSet(bench.id, last.id, 8, 50.0),
                    clock(),
                ).draft
        val model = show(draft)

        compose.onNodeWithContentDescription("Satzoptionen").performClick()
        compose.waitForIdle()
        val unset = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Nicht gesetzt")
        compose.onNodeWithText("RPE").assert(unset)
        compose.onNodeWithText("RIR").assert(unset)
        compose.onNodeWithContentDescription("RPE höher").performClick()
        compose.onNodeWithText("RPE 1").assertExists()
        compose.onNodeWithContentDescription("RPE höher").performClick()
        compose.onNodeWithText("RPE 1.5").assertExists()
        compose.onNodeWithText("Wie Satz davor").performClick()
        compose.waitForIdle()
        val copied = active(model).exercises[0].sets.last()
        assertEquals(5, copied.reps)
        assertEquals(40.0, copied.weightKg)

        compose.onNodeWithText("Als Aufwärmsatz").performClick()
        compose.waitForIdle()
        assertTrue(active(model).exercises[0].sets.any { it.warmup })
    }

    @Test
    fun cardioMenuOnlyOffersMoves() {
        val rower =
            exercise("rower", kind = dev.stammkneipe.makarra.model.ExerciseKind.Cardio)
                .copy(displayName = "Ruderergometer")
        val draft =
            reducer.addExercise(
                reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), bank),
                rower,
            )
        val model = show(draft)

        openMenu("Ruderergometer")
        compose.onNodeWithText("Nach oben").assertExists()
        compose.onNodeWithText("Satz hinzufügen").assertDoesNotExist()
        compose.onNodeWithText("Nach oben").performClick()
        compose.waitForIdle()

        assertEquals(listOf("rower", "bank"), active(model).exercises.map { it.exerciseId })
    }
}
