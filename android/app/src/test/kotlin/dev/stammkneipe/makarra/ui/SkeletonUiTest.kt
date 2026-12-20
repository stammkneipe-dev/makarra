package dev.stammkneipe.makarra.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanListActions
import dev.stammkneipe.makarra.ui.planning.PlanListScreen
import dev.stammkneipe.makarra.ui.planning.PlanListState
import dev.stammkneipe.makarra.ui.planning.plan
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** The skeleton gate: 250 ms, cancellable, and never over cache, errors, or a loaded empty list. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class SkeletonUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val today = CalendarDate("2026-12-08")

    private val actions =
        object : PlanListActions {
            override fun start(plan: Plan) = Unit

            override fun skip(plan: Plan) = Unit

            override fun delete(plan: Plan) = Unit

            override fun newTemplate() = Unit

            override fun newPlan(date: CalendarDate?) = Unit

            override fun editTemplate(template: Template) = Unit

            override fun deleteTemplate(template: Template) = Unit

            override fun pause(
                template: Template,
                paused: Boolean,
            ) = Unit

            override fun dismissFailure() = Unit
        }

    @Composable
    private fun planScreen(
        plans: Load<List<Plan>>,
        templates: Load<List<Template>> = Load.Ready(emptyList()),
    ) = PlanListScreen(
        state = PlanListState(today = today, plans = plans, templates = templates),
        actions = actions,
    )

    @Test
    fun aFastLoadNeverShowsTheSkeleton() {
        compose.mainClock.autoAdvance = false
        var loading by mutableStateOf(true)
        compose.setContent {
            MakarraTheme {
                if (rememberSkeletonVisible(loading)) Text("skeleton") else Text("content")
            }
        }
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithText("skeleton").assertDoesNotExist()

        loading = false
        compose.mainClock.advanceTimeBy(200)

        compose.onNodeWithText("content").assertExists()
        compose.onNodeWithText("skeleton").assertDoesNotExist()
    }

    @Test
    fun aSlowLoadShowsTheSkeletonAfterTheDelay() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MakarraTheme {
                if (rememberSkeletonVisible(true)) Text("skeleton") else Text("nothing")
            }
        }
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithText("skeleton").assertDoesNotExist()

        compose.mainClock.advanceTimeBy(100)

        compose.onNodeWithText("skeleton").assertExists()
    }

    @Test
    fun aColdPlanLoadAnnouncesLoadingOnceAndIsNotInteractive() {
        compose.mainClock.autoAdvance = false
        compose.setContent { MakarraTheme { planScreen(Load.Loading) } }

        compose.mainClock.advanceTimeBy(300)

        compose.onAllNodesWithContentDescription("Wird geladen").assertCountEquals(1)
        // The skeleton itself is not interactive: no clickable node wraps it.
        compose
            .onNode(hasClickAction() and hasAnyDescendant(hasContentDescription("Wird geladen")))
            .assertDoesNotExist()
    }

    @Test
    fun aCachedPlanListIsShownWithoutASkeleton() {
        compose.mainClock.autoAdvance = false
        compose.setContent { MakarraTheme { planScreen(Load.Ready(listOf(plan("p1", today.iso)))) } }

        compose.mainClock.advanceTimeBy(300)

        compose.onNodeWithText("Push").assertExists()
        compose.onAllNodesWithContentDescription("Wird geladen").assertCountEquals(0)
    }

    @Test
    fun aFailedLoadShowsTheErrorWithoutASkeleton() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MakarraTheme { planScreen(Load.Failed(ApiFailure.Network(IOException("offline")))) }
        }

        compose.mainClock.advanceTimeBy(300)

        compose.onNodeWithText("Der Server ist nicht erreichbar. Prüfe die Verbindung.").assertExists()
        compose.onAllNodesWithContentDescription("Wird geladen").assertCountEquals(0)
    }

    @Test
    fun aLoadedEmptyListShowsItsEmptyStateWithoutASkeleton() {
        compose.mainClock.autoAdvance = false
        compose.setContent { MakarraTheme { planScreen(Load.Ready(emptyList())) } }

        compose.mainClock.advanceTimeBy(300)

        compose.onNodeWithText("Für die nächsten sieben Tage ist nichts geplant.").assertExists()
        compose.onAllNodesWithContentDescription("Wird geladen").assertCountEquals(0)
    }
}
