package dev.stammkneipe.makarra.ui.planning

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Plan list's empty text counts endurance units, not only strength plans. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class PlanListEmptyUiTest {
    @get:Rule
    val compose = createComposeRule()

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

    private fun state(endurance: List<EndurancePlan>) =
        PlanListState(
            today = CalendarDate("2026-12-14"),
            plans = Load.Ready(emptyList()),
            templates = Load.Ready(emptyList()),
            endurancePlans = Load.Ready(endurance),
        )

    @Test
    fun anEnduranceUnitKeepsTheEmptyTextAway() {
        compose.setContent {
            MakarraTheme {
                PlanListScreen(state(listOf(endurancePlan("e1", "2026-12-14"))), actions)
            }
        }

        compose.onNodeWithText("Für die nächsten sieben Tage ist nichts geplant.").assertDoesNotExist()
        compose.onNodeWithText("Lauf").assertExists()
    }

    @Test
    fun withoutAnyPlanTheEmptyTextShows() {
        compose.setContent { MakarraTheme { PlanListScreen(state(emptyList()), actions) } }

        compose.onNodeWithText("Für die nächsten sieben Tage ist nichts geplant.").assertExists()
    }
}
