package dev.stammkneipe.makarra.ui.training

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.model.WorkoutCommand
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.training.FinishOutcome
import dev.stammkneipe.makarra.training.Finisher
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.RecordingEffects
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.training.exercise
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.exercises.CatalogFakeApi
import dev.stammkneipe.makarra.ui.exercises.MachineSettingsDeps
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.LocalTemplateSaver
import dev.stammkneipe.makarra.ui.planning.TemplateSaver
import dev.stammkneipe.makarra.ui.planning.template
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The live workout at the iOS places (LiveTrainingView.swift): options menu top-leading, "+" top-trailing,
 * the floating bar with the next action and finish behind "Training beenden?", the settings line under the
 * exercise name, and "Als Vorlage speichern" on the posted screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class LiveParityUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val reducer = DefaultWorkoutReducer()
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val today = CalendarDate("2026-12-08")
    private val bank = exercise("bank").copy(displayName = "Bankdrücken")
    private val row = exercise("row").copy(displayName = "Kabelrudern")

    private class Recording(
        private val store: MemoryDraftStore,
    ) : Finisher {
        var finishes = 0

        override suspend fun finish(): FinishOutcome {
            finishes += 1
            store.save(null)
            return FinishOutcome.Posted
        }

        override suspend fun discard() = store.save(null)

        override fun takePlanNotice(): String? = null

        override fun takePostedSessionId(): String = "srv-1"
    }

    private fun draft(vararg names: dev.stammkneipe.makarra.model.Exercise): WorkoutDraft =
        names.fold(reducer.free(today, "app-test", "Test", clock())) { d, e -> reducer.addExercise(d, e) }

    private fun toggle(
        draft: WorkoutDraft,
        exercise: dev.stammkneipe.makarra.model.LocalId,
        set: dev.stammkneipe.makarra.model.LocalId,
    ) = reducer.reduce(draft, WorkoutCommand.ToggleSet(exercise, set), clock()).draft

    private fun WorkoutDraft.allDone(): WorkoutDraft =
        exercises
            .fold(this) { d, e ->
                e.sets.fold(d) { acc, set -> toggle(acc, e.id, set.id) }
            }.copy(rest = dev.stammkneipe.makarra.model.RestState.Idle)

    private fun show(
        start: WorkoutDraft,
        sources: ExerciseSources = ExerciseSources(),
        saver: TemplateSaver? = null,
    ): Pair<LiveWorkoutViewModel, Recording> {
        val store = MemoryDraftStore(start)
        val finisher = Recording(store)
        val model = LiveWorkoutViewModel(store, reducer, clock, RecordingEffects(), TrainingPrefs.Defaults, finisher)
        compose.setContent {
            CompositionLocalProvider(LocalTemplateSaver provides saver) {
                MakarraTheme { KraftScreen(model, today = { today }, onAddExercise = {}, sources = sources) }
            }
        }
        compose.waitForIdle()
        return model to finisher
    }

    private fun active(model: LiveWorkoutViewModel) = assertIs<LiveState.Active>(model.state.value).draft

    @Test
    fun returningToStrengthKeepsTheDraftAndRestDeadlineUntilDiscard() {
        val start = draft(bank, row)
        val first = start.exercises.first()
        val resting = toggle(start, first.id, first.sets.first().id)
        val store = MemoryDraftStore(resting)
        val model = LiveWorkoutViewModel(store, reducer, clock, finisher = Recording(store))
        val kraft = kraftTab(model, { today }, ExerciseSources())
        compose.setContent {
            MakarraTheme { MakarraNav(screens = mapOf(AppDestination.Today to kraft)) }
        }
        compose.onNodeWithContentDescription("Trainingsoptionen").assertIsDisplayed()
        compose.onNodeWithText("Pause").assertIsDisplayed()
        compose.onNodeWithText("Fortschritt").performClick()
        compose.onNodeWithContentDescription("Trainingsoptionen").assertDoesNotExist()
        compose.onNodeWithText("Heute").performClick()
        compose.onNodeWithContentDescription("Trainingsoptionen").assertIsDisplayed()
        assertEquals(resting, active(model))
        compose.runOnIdle { model.discard() }
        compose.onNodeWithContentDescription("Trainingsoptionen").assertDoesNotExist()
        compose.onNodeWithText("Fortschritt").assertIsDisplayed()
    }

    @Test
    fun adjustingAnotherExerciseEditsAndCompletesOnlyThatSetThenReturnsToNext() {
        val (model, _) = show(draft(bank, row))
        compose.onAllNodesWithText("Körper").onLast().performClick()
        compose.onNodeWithContentDescription("1 kg mehr").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("erledigen", substring = true).performClick()
        compose.waitForIdle()

        val exercises = active(model).exercises
        val first = exercises.first().sets.first()
        val last = exercises.last().sets.last()
        assertEquals(null, first.weightKg)
        assertEquals(false, first.done)
        assertEquals(1.0, last.weightKg)
        assertEquals(true, last.done)
        compose.onNodeWithContentDescription("1 kg mehr").assertDoesNotExist()
        compose.onNodeWithContentDescription("Bankdrücken · Satz 1 erledigen").assertIsDisplayed()
    }

    @Test
    fun theOptionsMenuHasTheIosEntriesInOrderAndTheTopBarNoLongerFinishes() {
        val start = draft(bank, row)
        val first = start.exercises[0]
        show(toggle(start, first.id, first.sets[0].id))

        compose.onNodeWithText("Beenden").assertDoesNotExist()
        compose.onNodeWithContentDescription("Übung hinzufügen").assertIsDisplayed()
        compose.onNodeWithContentDescription("Trainingsoptionen").performClick()

        val entries =
            listOf(
                "Reihenfolge",
                "Training vorzeitig beenden",
                "Bildschirm im Training an lassen",
                "Training verwerfen",
            )
        val tops =
            entries.map {
                compose
                    .onNodeWithText(it)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot.top
            }
        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun earlyFinishAsksWithTheOpenSetCountAndKeepTrainingCancels() {
        val one = draft(bank)
        val bench = one.exercises[0].id
        val start = reducer.addWorkSet(reducer.addWorkSet(one, bench), bench)
        val first = start.exercises[0]
        val (model, finisher) = show(toggle(start, first.id, first.sets[0].id))
        val open = active(model).exercises[0].sets.count { !it.done }

        compose.onNodeWithContentDescription("Trainingsoptionen").performClick()
        compose.onNodeWithText("Training vorzeitig beenden").performClick()
        compose.onNodeWithText("Training beenden?").assertIsDisplayed()
        compose.onNodeWithText("Noch $open Sätze offen. Offene Sätze werden nicht gespeichert.").assertIsDisplayed()
        compose.onNodeWithText("Weiter trainieren").performClick()

        compose.onNodeWithText("Training beenden?").assertDoesNotExist()
        assertEquals(0, finisher.finishes)
        assertNotNull(active(model))
    }

    @Test
    fun theBarTicksTheNextSetThenFinishesBehindTheConfirmation() {
        val (model, finisher) = show(draft(bank))

        compose.onNodeWithContentDescription("Bankdrücken · Satz 1 erledigen").performClick()
        compose.waitForIdle()
        assertEquals(true, active(model).exercises[0].sets[0].done)
        compose.onNodeWithText("Pause").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pause überspringen").assertIsDisplayed()

        repeat(active(model).exercises[0].sets.count { !it.done }) {
            compose.onNodeWithContentDescription("erledigen", substring = true).performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription("Training beenden").performClick()
        compose.onNodeWithText("Alle Sätze erledigt.").assertIsDisplayed()
        compose.onNodeWithText("Beenden").performClick()
        compose.waitForIdle()

        assertEquals(1, finisher.finishes)
        assertIs<LiveState.Posted>(model.state.value)
    }

    @Test
    fun theMachineSettingsLineSitsUnderTheNameAndOpensTheEditor() {
        val stored = listOf(ExerciseSetting("Sitz", "4"), ExerciseSetting("Polster", "2"))
        val api = CatalogFakeApi().apply { settingsReply = { stored } }
        show(draft(bank), ExerciseSources(settings = MachineSettingsDeps(api) {}))

        val name = compose.onNodeWithText("Bankdrücken").fetchSemanticsNode().boundsInRoot
        val line =
            compose
                .onNodeWithText("Sitz 4 · Polster 2")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        assertTrue(line.top >= name.bottom, "line $line not under name $name")
        compose.onNodeWithContentDescription("Einstellungen: Sitz 4, Polster 2").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Sichern").assertIsDisplayed()
    }

    @Test
    fun thePostedScreenOffersSaveAsTemplateRightAfterTeilen() {
        val (model, _) = show(draft(bank).allDone(), saver = { _, title -> Call.Ok(template("t1", title)) })
        model.finish()
        compose.waitForIdle()

        val posted = assertIs<LiveState.Posted>(model.state.value)
        assertEquals("srv-1", posted.session.id)
        val share = compose.onNodeWithText("Teilen").fetchSemanticsNode().boundsInRoot
        val save =
            compose
                .onNodeWithText("Als Vorlage speichern")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        val ok = compose.onNodeWithText("OK").fetchSemanticsNode().boundsInRoot
        assertTrue(save.top >= share.bottom && ok.top >= save.bottom, "share $share, save $save, ok $ok")
    }

    @Test
    fun withoutASaverThePostedScreenOffersNoTemplate() {
        val (model, _) = show(draft(bank).allDone())
        model.finish()
        compose.waitForIdle()

        compose.onNodeWithText("Teilen").assertIsDisplayed()
        compose.onNodeWithText("Als Vorlage speichern").assertDoesNotExist()
    }
}
