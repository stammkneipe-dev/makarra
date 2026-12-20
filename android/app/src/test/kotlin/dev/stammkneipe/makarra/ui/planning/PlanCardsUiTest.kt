package dev.stammkneipe.makarra.ui.planning

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanExercise
import dev.stammkneipe.makarra.model.PlanSet
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.training.exercise
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.assertEquals

/** Plan cards show the exercise rows with localized sets summaries and the how-to info button. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class PlanCardsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val bank =
        exercise("bank").copy(
            displayName = "Bankdrücken",
            instructions = listOf("Lege dich flach auf die Bank."),
            displayInstructions = listOf("Lege dich flach auf die Bank."),
            imageCount = 0,
        )

    private fun strengthSet(
        id: String,
        number: Int,
        reps: Int = 8,
        weight: Double = 60.0,
    ) = PlanSet(id, number, reps, weight, 120, null, null, null, false)

    private fun plan() =
        Plan(
            id = "p1",
            clientRequestId = null,
            plannedOn = CalendarDate("2026-12-08"),
            title = "Push",
            notes = null,
            status = PlanStatus.Planned,
            sessionId = null,
            exercises =
                listOf(
                    PlanExercise(
                        id = "pe-bank",
                        exerciseId = "bank",
                        exerciseName = "Bench press",
                        exerciseNameDe = "Bankdrücken",
                        exerciseDisplayName = "Bankdrücken",
                        exerciseMeasure = ExerciseMeasure.Reps,
                        position = 1,
                        notes = null,
                        superset = null,
                        warmupSets = emptyList(),
                        sets = (1..3).map { strengthSet("s$it", it) },
                    ),
                    PlanExercise(
                        id = "pe-plank",
                        exerciseId = "plank",
                        exerciseName = "Plank",
                        exerciseNameDe = "Unterarmstütz",
                        exerciseDisplayName = "Unterarmstütz",
                        exerciseMeasure = ExerciseMeasure.Time,
                        position = 2,
                        notes = null,
                        superset = null,
                        warmupSets = emptyList(),
                        sets =
                            (1..2).map {
                                PlanSet("pl$it", it, 1, null, 60, 45, null, null, false)
                            },
                    ),
                    PlanExercise(
                        id = "pe-row",
                        exerciseId = "rowing",
                        exerciseName = "Rowing Machine",
                        exerciseNameDe = "Rudergerät",
                        exerciseDisplayName = "Rudergerät",
                        exerciseMeasure = ExerciseMeasure.Reps,
                        position = 3,
                        notes = null,
                        superset = null,
                        warmupSets = emptyList(),
                        sets = listOf(PlanSet("rw1", 1, 1, null, 120, 300, null, 3, false)),
                    ),
                ),
            createdAt = "2026-12-01T00:00:00Z",
            updatedAt = "2026-12-01T00:00:00Z",
        )

    private object NoActions : PlanListActions {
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

    @Test
    fun planListCardShowsRowsAndOpensTheInfoDialog() {
        compose.setContent {
            MakarraTheme {
                PlanListScreen(
                    state =
                        PlanListState(
                            today = CalendarDate("2026-12-08"),
                            plans = Load.Ready(listOf(plan())),
                            templates = Load.Ready(emptyList()),
                        ),
                    actions = NoActions,
                    onBack = {},
                    loadExercise = { id -> bank.takeIf { it.id == id } },
                )
            }
        }
        compose.waitForIdle()

        listOf("Bankdrücken", "3 × 8 · 60 kg", "Unterarmstütz", "2 × 45 s", "Rudergerät", "5:00 · Stufe 3").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        compose.onNodeWithContentDescription("Ausführung Bankdrücken").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1. Lege dich flach auf die Bank.").assertExists()
        compose.onNodeWithText("Einstellungen").assertDoesNotExist()
    }

    @Test
    fun formatRulesMatchIos() {
        assertEquals("30 s", holdDurationText(30))
        assertEquals("1:30 min", holdDurationText(90))
        assertEquals("1:00:05 h", holdDurationText(3605))
        assertEquals("5:00", cardioDurationText(300))
        assertEquals("1:30", cardioDurationText(90))
        assertEquals("1:05:05", cardioDurationText(3905))
        assertEquals("1,5", kilometersText(1500, Locale.GERMAN))
        assertEquals("1.5", kilometersText(1500, Locale.US))
    }
}
