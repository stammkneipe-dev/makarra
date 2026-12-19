package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseProgress
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load
import java.time.LocalDate
import java.time.temporal.IsoFields

/** The week section of the Kraft tab, iOS `KraftWeekSection`: it sits right under "Heute". */
internal fun LazyListScope.kraftWeekSection(state: KraftStatsState) = weeksSection(state)

/** The stats below the planning sections (heatmap, muscles, progression), as iOS `KraftStatsSections`. */
internal fun LazyListScope.statsSections(
    state: KraftStatsState,
    onOpenProgress: (dev.stammkneipe.makarra.model.ExerciseProgress) -> Unit,
) {
    heatmapSections(state.weeks)
    musclesSection(state)
    progressionSection(state, onOpenProgress)
    calculatorSection(state)
}

internal fun LazyListScope.calculatorSection(state: KraftStatsState) {
    val best =
        when (val progression = state.progression) {
            is Load.Ready -> progression.value.maxByOrNull { it.lastE1rmKg ?: 0.0 }
            else -> null
        }
    item(key = "calculator") {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            DashSectionTitle(stringResource(R.string.stats_calc_title))
            DashCard { CalculatorCard(best?.lastE1rmKg, best?.exerciseDisplayName) }
        }
    }
}

private fun LazyListScope.weeksSection(state: KraftStatsState) {
    when (val weeks = state.weeks) {
        Load.Loading ->
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                    DashSectionTitle(stringResource(R.string.kraft_week_title))
                    DashCard {
                        Box(Modifier.fillMaxWidth().padding(Dash.pad), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        is Load.Failed ->
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                    DashSectionTitle(stringResource(R.string.kraft_week_title))
                    DashCard { FailureText(weeks.failure) }
                }
            }
        is Load.Ready -> item { DashCard { WeekChart(weeks.value) } }
    }
}

private fun LazyListScope.musclesSection(state: KraftStatsState) {
    val muscles = state.muscles as? Load.Ready ?: return
    if (muscles.value.isEmpty()) return
    item {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            DashSectionTitle(stringResource(R.string.stats_muscles_title))
            DashCard {
                muscles.value.forEachIndexed { index, summary ->
                    if (index > 0) HorizontalDivider(color = dashColors().hairline)
                    MuscleRow(summary)
                }
            }
        }
    }
}

private fun LazyListScope.progressionSection(
    state: KraftStatsState,
    onOpenProgress: (dev.stammkneipe.makarra.model.ExerciseProgress) -> Unit,
) {
    val progression = state.progression as? Load.Ready ?: return
    if (progression.value.isEmpty()) return
    item {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            DashSectionTitle(stringResource(R.string.stats_progression_title))
            DashCard {
                progression.value.forEachIndexed { index, progress ->
                    if (index > 0) HorizontalDivider(color = dashColors().hairline)
                    ProgressRow(progress, onOpenProgress)
                }
            }
        }
    }
}

/** The ISO week number of this week's Monday, like iOS `KraftStats.weekLabel` ("KW 47"). */
internal fun WeekStat.isoWeekNumber(): Int = LocalDate.parse(weekStart.iso).get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
