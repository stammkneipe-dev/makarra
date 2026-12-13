package dev.stammkneipe.makarra

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ExerciseProgress
import dev.stammkneipe.makarra.model.LiftSummary
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.MuscleSummary
import dev.stammkneipe.makarra.model.Progression
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.stats.KraftStatsScreen
import dev.stammkneipe.makarra.ui.stats.KraftStatsState
import org.junit.Rule
import org.junit.Test

/** #256/#dashboards fixture rendering: the populated stats dashboard shows ring, bars, progression, muscles. */
class DashboardFixtureTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun populatedStatsDashboardRenders() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val state =
            KraftStatsState(
                weeks =
                    Load.Ready(
                        WeeksResponse(
                            target = 3,
                            weeks =
                                listOf(
                                    week("2026-11-30", strength = 1),
                                    week("2026-12-07", strength = 2),
                                ),
                        ),
                    ),
                progression = Load.Ready(listOf(progress())),
                muscles =
                    Load.Ready(
                        listOf(
                            MuscleSummary(
                                muscle = Muscle.Chest,
                                currentSets = 9.5,
                                averageSets = 8.0,
                                weeksAveraged = 7,
                            ),
                        ),
                    ),
            )
        compose.setContent {
            MakarraTheme { KraftStatsScreen(state, onOpen = {}, onBack = {}) }
        }
        compose.onNodeWithText(context.getString(R.string.stats_week_fraction, 2, 3)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.kraft_last_weeks_title)).assertIsDisplayed()
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose
            .onNodeWithText(context.getString(R.string.stats_muscle_sets_average, "9.5", "8.0"))
            .performScrollTo()
            .assertIsDisplayed()
    }

    private fun week(
        start: String,
        strength: Int,
    ): WeekStat =
        WeekStat(
            weekStart = CalendarDate(start),
            weekEnd = CalendarDate("2026-12-13"),
            strengthSessions = strength,
            bikeSessions = 0,
            swimSessions = 0,
            swimMinutes = 0,
            swimDistanceM = 0,
            metTarget = strength >= 3,
        )

    private fun progress(): ExerciseProgress =
        ExerciseProgress(
            exerciseId = "bench",
            exerciseName = "Bench press",
            exerciseNameDe = "Bankdrücken",
            exerciseDisplayName = "Bankdrücken",
            muscleGroup = "chest",
            lastPerformedOn = CalendarDate("2026-12-08"),
            lastBest = LiftSummary(weightKg = 80.0, reps = 5, durationS = null),
            firstBestInWindow = null,
            sessionsInWindow = 4,
            suggestion = Progression.AddWeight(weightKg = 82.5, reps = 5, sets = 3),
            lastE1rmKg = 93.3,
        )
}
