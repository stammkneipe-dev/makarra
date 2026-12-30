package dev.stammkneipe.makarra.ui.training

import android.Manifest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.MuscleVolume
import dev.stammkneipe.makarra.model.ProgramLiftResult
import dev.stammkneipe.makarra.model.ProgramRunPatch
import dev.stammkneipe.makarra.model.ProgramRunStatus
import dev.stammkneipe.makarra.model.ProgramSummary
import dev.stammkneipe.makarra.model.ProgressionOverview
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.RecordingEffects
import dev.stammkneipe.makarra.training.exercise
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.PlanStarter
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.PlanningFakeApi
import dev.stammkneipe.makarra.ui.planning.PlanningFakeMirror
import dev.stammkneipe.makarra.ui.planning.endurancePlan
import dev.stammkneipe.makarra.ui.planning.plan
import dev.stammkneipe.makarra.ui.planning.planTab
import dev.stammkneipe.makarra.ui.planning.planningQueue
import dev.stammkneipe.makarra.ui.planning.program
import dev.stammkneipe.makarra.ui.planning.run
import dev.stammkneipe.makarra.ui.stats.MUSCLES_JSON
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.stats.StatsFakeApi
import dev.stammkneipe.makarra.ui.stats.decode
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.test.assertTrue

/** The planning, program, and stats routes the Kraft overview reads, over the shared fakes. */
private class OverviewFakeApi(
    planning: PlanningFakeApi,
    private val stats: StatsFakeApi,
) : MakarraApi by planning {
    override suspend fun weeks(weeks: Int) = stats.weeks()

    override suspend fun progression(): ProgressionOverview = stats.progression()

    override suspend fun muscleVolume(weeks: Int): MuscleVolume = decode(MUSCLES_JSON)
}

/** Exercise the real Kraft entry point, including the inline stats below the workout starts. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h1600dp")
class KraftOverviewTest {
    @get:Rule
    val compose = createComposeRule()

    private val planning = PlanningFakeApi()
    private val stats = StatsFakeApi()
    private val api = OverviewFakeApi(planning, stats)
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val model =
        LiveWorkoutViewModel(MemoryDraftStore(), DefaultWorkoutReducer(), clock, RecordingEffects())
    private val planningDeps =
        PlanningDeps(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()) {}, clock, { "de" }) {}
    private val statsDeps = StatsDeps(api, onUnauthorized = {})

    @Before
    fun grantNotifications() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun theWeekStaysOnTodayAndDetailStatsMoveToProgress() {
        planning.plansReply = { emptyList() }
        stats.progressionReply = { ProgressionOverview(emptyList()) }
        setOverview()

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Kraft diese Woche"))
        compose.onNodeWithText("Kraft diese Woche").assertIsDisplayed()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Alle Statistiken"))
        compose.onNodeWithText("Alle Statistiken").assertIsDisplayed()
    }

    @Test
    fun emptyTodayComesFirstAndFreeStartStartsTheWorkout() {
        planning.plansReply = { emptyList() }
        setOverview()

        val todayTop =
            compose
                .onNodeWithText("Heute ist nichts geplant")
                .fetchSemanticsNode()
                .boundsInWindow.top
        val statsTop =
            compose
                .onAllNodesWithText("Kraft diese Woche")[0]
                .fetchSemanticsNode()
                .boundsInWindow.top
        assertTrue(todayTop < statsTop, "today $todayTop stats $statsTop")

        compose.onNodeWithText("Training planen").assertIsDisplayed()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Muskelgruppen"))
        compose.onNodeWithText("Muskelgruppen").assertIsDisplayed()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Freies Training"))
        compose.onNodeWithText("Freies Training").performClick()
        compose.waitForIdle()
        assertTrue(model.state.value is LiveState.Active, model.state.value.toString())
    }

    @Test
    fun enduranceAloneHidesTheEmptyTodayCard() {
        planning.plansReply = { emptyList() }
        planning.enduranceReply = { listOf(endurancePlan("e1", "2026-12-08")) }
        setOverview()

        compose.onNodeWithText("Heute ist nichts geplant").assertDoesNotExist()
        compose.onNodeWithText("Lauf").assertExists()
    }

    @Test
    fun plannedTodayComesBeforeTheStats() {
        planning.plansReply = { listOf(plan("p1", "2026-12-08")) }
        setOverview()

        val statsTop =
            compose
                .onAllNodesWithText("Kraft diese Woche")[0]
                .fetchSemanticsNode()
                .boundsInWindow.top
        val todayTop =
            compose
                .onAllNodesWithText("Heute")[0]
                .fetchSemanticsNode()
                .boundsInWindow.top
        assertTrue(todayTop < statsTop, "today $todayTop stats $statsTop")
        compose.onNodeWithText("Push").assertIsDisplayed()
        compose.onNodeWithText("Starten").assertIsDisplayed()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Freies Training"))
        compose.onNodeWithText("Freies Training").assertIsDisplayed()
    }

    @Test
    fun plannedTodayShowsExerciseRowsAndInfo() {
        planning.plansReply = { listOf(plan("p1", "2026-12-08")) }
        val bank =
            exercise("bench").copy(
                displayName = "Bankdrücken",
                instructions = listOf("Lege dich flach auf die Bank."),
                displayInstructions = listOf("Lege dich flach auf die Bank."),
                imageCount = 0,
            )
        setOverview(ExerciseSources(info = { id -> bank.takeIf { it.id == id } }))

        compose.onNodeWithText("Bankdrücken").assertExists()
        compose.onNodeWithText("1 × 8 · 60 kg").assertExists()
        compose.onNodeWithContentDescription("Ausführung Bankdrücken").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1. Lege dich flach auf die Bank.").assertExists()
    }

    @Test
    fun withoutARunTheProgramSectionOffersTheChoiceBelowTheWeek() {
        planning.plansReply = { emptyList() }
        setOverview()

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Trainingsplan wählen"))
        val week = top("Kraft diese Woche")
        val program = top("Trainingsplan wählen")
        assertTrue(top("Heute ist nichts geplant") < week && week < program, "week $week program $program")
    }

    @Test
    fun aRunWithItsOwnStartComesBeforeTodayWhenNothingIsPlanned() {
        planning.plansReply = { emptyList() }
        planning.currentRunReply = { run("r1") }
        setOverview()

        val program = top("GZCLP")
        val today = top("Heute ist nichts geplant")
        assertTrue(program < today, "program $program today $today")
        // TalkBack reads the bar as one element: the plan, then its progress.
        compose
            .onNode(hasContentDescription("Trainingsplan GZCLP"))
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Woche 2 von 12 · Einheit 5 von 36"),
            )
        compose.onNodeWithText("Als Nächstes: A2").assertExists()
        // The empty day still offers both starts, as on iOS.
        compose.onNodeWithText("Freies Training").assertExists()
    }

    @Test
    fun theRunMenuEndsTheRunAfterAConfirm() {
        planning.plansReply = { listOf(plan("p1", "2026-12-08")) }
        planning.currentRunReply = { run("r1") }
        setOverview()

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Plan bearbeiten"))
        compose.onNodeWithContentDescription("Plan bearbeiten").performClick()
        compose.onNodeWithText("Tage ändern").assertIsDisplayed()
        compose.onNodeWithText("Gewichte mitwachsen lassen").assertIsDisplayed()
        compose.onNodeWithText("Plan beenden").performClick()
        compose.onNodeWithText("Plan beenden?").assertIsDisplayed()
        compose.onNodeWithText("Beenden").performClick()
        compose.waitForIdle()

        assertTrue(planning.runPatches.single().second == ProgramRunPatch.End, planning.runPatches.toString())
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Trainingsplan wählen"))
    }

    @Test
    fun aFinishedRunShowsTheSummaryWithRepeatAndClose() {
        planning.plansReply = { listOf(plan("p1", "2026-12-08")) }
        val lifts = listOf(ProgramLiftResult("squat", "Squat", null, "Kniebeuge", 60.0, 97.5, 37.5))
        planning.currentRunReply = {
            val summary = ProgramSummary(36, 52_300.0, lifts)
            run("r1").copy(status = ProgramRunStatus.Completed, next = null, summary = summary)
        }
        setOverview()

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Trainingsplan abgeschlossen"))
        compose.onNodeWithText("36 Einheiten erledigt").assertExists()
        compose.onNodeWithText("52,3 t bewegt").assertExists()
        compose.onNodeWithText("60 → 97,5 kg (+37,5 kg)").assertExists()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Schließen"))
        compose.onNodeWithText("Wiederholen").assertExists()
        compose.onNodeWithText("Schließen").performClick()
        compose.waitForIdle()
        assertTrue(planning.runPatches.single().second == ProgramRunPatch.Dismiss, planning.runPatches.toString())
    }

    @Test
    fun completionNamesTheSuggestedProgramAndOpensItsDetail() {
        planning.currentRunReply = { run("r").copy(status = ProgramRunStatus.Completed, next = null) }
        val next = program("next", title = "Kraft B")
        planning.programsReply = { listOf(program("gzclp").copy(nextProgramId = next.id), next) }
        planning.programReply = { next }
        setOverview()

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Nächster Plan"))
        compose.onNodeWithText("Kraft B").performClick()
        compose.waitForIdle()

        assertTrue("program next" in planning.calls, planning.calls.toString())
        compose.onNodeWithText("Plan starten").assertExists()
    }

    @Test
    fun planningFromTheEmptyDayOpensThePlanTab() {
        planning.plansReply = { emptyList() }
        setOverview()

        compose.onNodeWithText("Training planen").performClick()
        compose.waitForIdle()
        // The Plan tab owns the editor now; the shell switches there instead of stacking a second copy.
        compose.onAllNodesWithText("Plan")[0].assertExists()
    }

    private fun top(text: String): Float =
        compose
            .onAllNodesWithText(text)[0]
            .fetchSemanticsNode()
            .boundsInWindow.top

    private fun setOverview(sources: ExerciseSources = ExerciseSources()) {
        val today = { CalendarDate("2026-12-08") }
        compose.setContent {
            MakarraTheme {
                MakarraNav(
                    screens =
                        mapOf(
                            AppDestination.Today to
                                kraftTab(
                                    model,
                                    today = today,
                                    sources = sources,
                                    planning = planningDeps,
                                    stats = statsDeps,
                                ),
                            AppDestination.Plan to planTab(planningDeps, PlanStarter(model, today)),
                        ),
                )
            }
        }
        compose.waitForIdle()
    }
}
