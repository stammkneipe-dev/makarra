package dev.stammkneipe.makarra.ui.planning

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.RecordingEffects
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.WidgetOpen
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale
import kotlin.test.assertTrue

/** The Plan tab's week strip: the displayed week is loaded, and a selected day narrows the list. */
@RunWith(RobolectricTestRunner::class)
// Tall enough that two plan cards below the new "Mein Trainingsplan" header are composed at once.
@Config(qualifiers = "de-w411dp-h1600dp")
class PlanWeekUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val api = PlanningFakeApi()
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val deps =
        PlanningDeps(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()) {}, clock, { "de" }) {}
    private val model = LiveWorkoutViewModel(MemoryDraftStore(), DefaultWorkoutReducer(), clock, RecordingEffects())

    private fun show() {
        compose.setContent {
            MakarraTheme {
                MakarraNav(
                    screens =
                        mapOf(
                            AppDestination.Plan to
                                planTab(deps, PlanStarter(model, { CalendarDate("2026-12-08") })),
                        ),
                    open = WidgetOpen(AppDestination.Plan, 1),
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun theDisplayedWeekIsLoadedAndTheArrowsMoveIt() {
        show()
        assertTrue("plans 2026-12-07 2026-12-13" in api.calls, api.calls.toString())
        // Neutral title: the shown week is not always the current one.
        compose.onNodeWithText("Woche").assertExists()
        compose.onNodeWithText("Diese Woche").assertDoesNotExist()

        compose.onNodeWithContentDescription("Nächste Woche").performClick()
        compose.waitForIdle()

        assertTrue("plans 2026-12-14 2026-12-20" in api.calls, api.calls.toString())
        compose.onNodeWithText("Aktuelle Woche").assertExists()
    }

    @Test
    fun dayAnnouncesBothDisciplinesAndClearingItRestoresTheWholeWeek() {
        api.plansReply = { listOf(plan("a", "2026-12-08"), plan("b", "2026-12-09", title = "Pull")) }
        api.enduranceReply = { listOf(endurancePlan("run", "2026-12-08")) }
        show()

        val tuesday = compose.onNodeWithText("8")
        tuesday.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Heute, Push, Lauf"))
        tuesday.performClick().assertIsSelected()
        compose.onNodeWithText("Pull").assertDoesNotExist()
        compose.onNodeWithText("Lauf").assertExists()
        tuesday.performClick().assertIsNotSelected()
        compose.onNodeWithText("Pull").assertExists()
    }

    @Test
    fun anEmptyDayPrefillsTheDateAndKeepsSaveDisabledWithoutExercises() {
        show()
        compose.onNodeWithText("9").performClick()
        compose.onNodeWithText("Keine Einheiten an diesem Tag.").assertExists()
        compose.onNodeWithText("Training planen").performClick()
        compose.onNodeWithText("Leer").performClick()

        compose.onNodeWithText(dayTitle(CalendarDate("2026-12-09"), Locale.GERMAN)).assertExists()
        compose.onNodeWithText("Sichern").assertIsNotEnabled()
    }

    @Test
    fun anActiveRoutineKeepsTheProgramCatalogReachable() {
        api.templatesReply = { listOf(template("routine", "Push", weekdays = listOf(1, 3))) }
        api.programsReply = { listOf(program("a")) }
        show()

        compose.onNodeWithText("Routinen (1)").assertExists()
        compose.onNodeWithText("Trainingspläne").performClick()
        compose.onNodeWithText("GZCLP").assertExists()
    }

    @Test
    fun selectingADayNarrowsThePlanList() {
        api.plansReply = { listOf(plan("a", "2026-12-08"), plan("b", "2026-12-09")) }
        show()
        compose.onAllNodesWithText("Push").assertCountEquals(2)

        compose.onNodeWithText("9").performClick()
        compose.waitForIdle()

        compose.onAllNodesWithText("Push").assertCountEquals(1)
    }
}
