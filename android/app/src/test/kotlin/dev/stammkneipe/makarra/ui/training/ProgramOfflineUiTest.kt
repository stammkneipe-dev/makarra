package dev.stammkneipe.makarra.ui.training

import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.RecordingEffects
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.PlanningFakeApi
import dev.stammkneipe.makarra.ui.planning.PlanningFakeMirror
import dev.stammkneipe.makarra.ui.planning.planningQueue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant

/** Offline the Kraft tab shows the empty program state and never leaves the skeleton up forever. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h1600dp")
class ProgramOfflineUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun offlineProgramLoadShowsChooseInsteadOfTheSkeleton() {
        val planning = PlanningFakeApi()
        val offline = { ApiFailure.Network(IOException("offline")) }
        planning.programsReply = { throw offline() }
        planning.currentRunReply = { throw offline() }
        val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
        val deps =
            PlanningDeps(
                planning,
                PlanningFakeMirror(planning),
                planningQueue(MemoryOutbox()) {},
                clock,
                { "de" },
            ) {}
        val model = LiveWorkoutViewModel(MemoryDraftStore(), DefaultWorkoutReducer(), clock, RecordingEffects())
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
                                    sources = ExerciseSources(),
                                    planning = deps,
                                ),
                        ),
                )
            }
        }
        compose.waitForIdle()

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Trainingsplan wählen"))
        compose.onNodeWithText("Trainingsplan wählen").assertExists()
    }
}
