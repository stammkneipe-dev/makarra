package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Milestone
import dev.stammkneipe.makarra.model.TrainingDay
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.JournalLink
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.share.MonthlyRecapDialog
import dev.stammkneipe.makarra.ui.share.currentMonth
import dev.stammkneipe.makarra.ui.share.heatmapSummary
import java.time.LocalDate

private val HEAT_CELL = 10.dp
private val HEAT_GAP = 3.dp
private val HEAT_CORNER = 2.dp
private const val HEAT_MAX_LEVEL = 4
private const val HEAT_ALPHA_1 = 0.25f
private const val HEAT_ALPHA_2 = 0.5f
private const val HEAT_ALPHA_3 = 0.75f
private val HEAT_ALPHAS = listOf(HEAT_ALPHA_1, HEAT_ALPHA_2, HEAT_ALPHA_3, 1f)
private const val SHOWN_BADGES = 6
private const val HALF = 2

/**
 * The year heatmap, the milestone ladders, and the monthly recap action, all from the weeks
 * response; a failed or loading weeks request leaves them out rather than showing an empty grid.
 */
internal fun LazyListScope.heatmapSections(weeks: Load<WeeksResponse>) {
    val response = (weeks as? Load.Ready)?.value ?: return
    if (response.days.isEmpty()) return
    val from =
        LocalDate.parse(
            response.weeks
                .firstOrNull()
                ?.weekStart
                ?.iso ?: response.days
                .first()
                .performedOn.iso,
        )
    val to =
        LocalDate.parse(
            response.weeks
                .lastOrNull()
                ?.weekEnd
                ?.iso ?: response.days
                .last()
                .performedOn.iso,
        )
    item {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            DashSectionTitle(stringResource(R.string.stats_heatmap_title))
            DashCard {
                TrainingHeatmap(response.days, from, to, Modifier.padding(Dash.pad))
            }
        }
    }
    if (response.milestones.isNotEmpty()) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                DashSectionTitle(stringResource(R.string.stats_milestones_title))
                DashCard {
                    MilestonesCard(response.milestones, Modifier.padding(Dash.pad))
                }
            }
        }
    }
    item {
        DashCard {
            MonthlyRecapSection(response.days)
        }
    }
}

/** The year as calendar columns, Monday first, kraft by sessions. Opens at today on the right. */
@Composable
internal fun TrainingHeatmap(
    days: List<TrainingDay>,
    from: LocalDate,
    to: LocalDate,
    modifier: Modifier = Modifier,
) {
    val weeks = remember(days, from, to) { heatWeeks(days, from, to) }
    val locale = currentLocale()
    val months = remember(weeks, locale) { heatMonths(weeks, locale) }
    val context = LocalContext.current
    val summary = remember(weeks) { heatmapSummary(context, weeks) }
    val scroll = rememberScrollState()
    LaunchedEffect(weeks) { scroll.scrollTo(scroll.maxValue) }
    Column(
        modifier.clearAndSetSemantics { contentDescription = summary },
        verticalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        Column(Modifier.horizontalScroll(scroll)) {
            HeatMonthRow(months, weeks.size, scroll)
            Row(horizontalArrangement = Arrangement.spacedBy(HEAT_GAP)) {
                weeks.forEach { week ->
                    Column(verticalArrangement = Arrangement.spacedBy(HEAT_GAP)) {
                        week.days.forEach { day ->
                            Box(
                                Modifier
                                    .size(HEAT_CELL)
                                    .background(
                                        color = heatColor(day?.level ?: -1),
                                        shape = RoundedCornerShape(HEAT_CORNER),
                                    ),
                            )
                        }
                    }
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
        ) {
            Text(
                stringResource(R.string.stats_heatmap_less),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (level in 0..HEAT_MAX_LEVEL) {
                Box(Modifier.size(HEAT_CELL).background(heatColor(level), RoundedCornerShape(HEAT_CORNER)))
            }
            Text(
                stringResource(R.string.stats_heatmap_more),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Match the grid's individually rounded cells and gaps. Scrolling only changes label placement. */
@Composable
private fun HeatMonthRow(
    months: List<HeatMonth>,
    weekCount: Int,
    scroll: ScrollState,
) {
    Layout(
        content = {
            months.forEach { mark ->
                Text(
                    mark.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    ) { measurables, _ ->
        val labels = measurables.map { it.measure(Constraints()) }
        val gap = HEAT_GAP.roundToPx()
        val step = HEAT_CELL.roundToPx() + gap
        layout(weekCount * step, labels.maxOfOrNull { it.height } ?: 0) {
            val viewport = scroll.value until scroll.value + scroll.viewportSize
            labels.forEachIndexed { index, label ->
                val nextWeek = months.getOrNull(index + 1)?.week ?: weekCount
                val month = months[index].week * step until nextWeek * step - gap
                heatLabelStart(month, viewport, label.width)?.let { label.placeRelative(it, 0) }
            }
        }
    }
}

/** One kraft ramp for all levels; a day outside the window stays transparent, a rest day a hairline. */
@Composable
private fun heatColor(level: Int): Color =
    when {
        level < 0 -> Color.Transparent
        level == 0 -> MaterialTheme.colorScheme.outlineVariant
        else ->
            MaterialTheme.colorScheme.primary.copy(
                alpha = HEAT_ALPHAS[(level - 1).coerceIn(0, HEAT_ALPHAS.lastIndex)],
            )
    }

/** The reached badges and the next goal with its bar. */
@Composable
internal fun MilestonesCard(
    milestones: List<Milestone>,
    modifier: Modifier = Modifier,
) {
    val next = milestones.firstOrNull { !it.achieved }
    val achieved = milestones.filter { it.achieved }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        next?.let { milestone ->
            Column(verticalArrangement = Arrangement.spacedBy(Dash.row / HALF)) {
                Text(
                    stringResource(R.string.stats_milestone_next, milestone.title()),
                    style = MaterialTheme.typography.bodyMedium,
                )
                LinearProgressIndicator(
                    progress = { milestone.value.toFloat() / maxOf(1, milestone.threshold) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(R.string.stats_milestone_progress, milestone.value, milestone.threshold),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        achieved.takeLast(SHOWN_BADGES).forEach { milestone ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dash.row / HALF),
            ) {
                Text("✓", color = MaterialTheme.colorScheme.primary)
                Text(milestone.title(), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** One milestone in the app language; an unknown kind from a newer server shows nothing. */
@Composable
internal fun Milestone.title(): String =
    when {
        isSessions -> stringResource(R.string.stats_milestone_sessions, threshold)
        isStreak -> stringResource(R.string.stats_milestone_streak, threshold)
        else -> ""
    }

/** Use one snapshot for both the month totals and the calendar in the shared image. */
@Composable
internal fun MonthlyRecapSection(
    days: List<TrainingDay>,
    modifier: Modifier = Modifier,
) {
    if (days.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val month = currentMonth()
    val recap = remember(days, month) { MonthlyRecap.from(days, month) }
    val total = pluralStringResource(R.plurals.recap_sessions, recap.sessions, recap.sessions)
    Box(modifier) {
        JournalLink(
            title = stringResource(R.string.recap_share),
            supporting = recap.title(currentLocale()) + " · " + total,
            onClick = { open = true },
        )
    }
    if (open) MonthlyRecapDialog(recap, days) { open = false }
}
