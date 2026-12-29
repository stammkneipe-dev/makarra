// The stats screen, its chart and its list helpers are one screen; splitting them would scatter the layout.
@file:Suppress("TooManyFunctions")

package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseProgress
import dev.stammkneipe.makarra.model.MuscleSummary
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.LocalProfileAccess
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.label
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.training.kg
import java.util.Locale

private val CHART_HEIGHT = 104.dp
private const val COMPACT_AXIS_SCALE = 1.2f
private const val CHART_WEEKS = 8
private const val BAR_FILL = 0.53f

/** The dashed target line's dash/gap lengths in px (iOS dash [4, 3]). */
private const val DASH_ON = 8f
private const val DASH_OFF = 6f

/** #164: the week chart, the progression list, and the muscle volume, each as the server sent it. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun KraftStatsScreen(
    state: KraftStatsState,
    onOpen: (ExerciseProgress) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title)) },
                navigationIcon = { BackButton(onBack) },
                actions = { LocalProfileAccess.current?.invoke() },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding -> KraftStatsBody(state, onOpen, Modifier.padding(padding).fillMaxSize()) }
}

/** The stats list without a top bar, for the Übersicht section of the Progress tab. */
@Composable
internal fun KraftStatsBody(
    state: KraftStatsState,
    onOpen: (ExerciseProgress) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(Dash.edge),
        verticalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        when (val weeks = state.weeks) {
            Load.Loading -> item { WeekStatsSkeleton() }
            is Load.Failed -> {
                item { DashSectionTitle(stringResource(R.string.stats_weeks_title)) }
                item { FailureText(weeks.failure) }
            }
            is Load.Ready -> {
                item { JournalPanel { WeekRing(weeks.value) } }
                item { WeekBars(weeks.value, MaterialTheme.colorScheme.background) }
            }
        }
        heatmapSections(state.weeks)
        // An empty progression is no card at all; a loading or failed one still says so.
        val progression = state.progression
        if (progression !is Load.Ready || progression.value.isNotEmpty()) {
            section(R.string.stats_progression_title, progression, { ProgressionSkeleton() }) { list ->
                item {
                    DashCard {
                        list.forEachIndexed { index, progress ->
                            if (index > 0) HorizontalDivider(color = dashColors().hairline)
                            ProgressRow(progress, onOpen)
                        }
                    }
                }
            }
        }
        calculatorSection(state)
        section(R.string.stats_muscles_title, state.muscles, { MuscleStatsSkeleton() }) { list ->
            item { MuscleVolumeCard(list, state.muscleWeeks) }
        }
    }
}

private fun <T> LazyListScope.section(
    title: Int,
    load: Load<T>,
    skeleton: @Composable () -> Unit,
    content: LazyListScope.(T) -> Unit,
) {
    item { DashSectionTitle(stringResource(title)) }
    when (load) {
        Load.Loading -> item { skeleton() }
        is Load.Failed -> item { FailureText(load.failure) }
        is Load.Ready -> content(load.value)
    }
}

/** The week summary card content: ring, target state, secondary counts, and the 8-week bars. */
@Composable
fun WeekChart(response: WeeksResponse) {
    WeekRing(response)
    WeekBars(response)
}

/** The week ring (iOS `WeekSummary`): strength sessions against the target, hairline track. */
@Composable
fun WeekRing(response: WeeksResponse) {
    val current = response.weeks.lastOrNull()
    val done = current?.strengthSessions ?: 0
    val colors = dashColors()
    val summary = stringResource(R.string.stats_week_summary, done, response.target)
    FlowRow(
        Modifier.fillMaxWidth(),
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.section),
        verticalArrangement = Arrangement.spacedBy(Dash.pad),
    ) {
        Box(Modifier.sizeIn(minWidth = 108.dp, minHeight = 108.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize().semantics { contentDescription = summary }) {
                val stroke = 8.dp.toPx()
                drawCircle(
                    color = colors.hairline,
                    style = Stroke(width = stroke),
                )
                val fraction =
                    if (response.target > 0) (done.toFloat() / response.target).coerceIn(0f, 1f) else 0f
                if (fraction > 0f) {
                    drawArc(
                        color = colors.kraft,
                        topLeft = Offset((size.width - size.minDimension) / 2, (size.height - size.minDimension) / 2),
                        size = Size(size.minDimension, size.minDimension),
                        startAngle = -90f,
                        sweepAngle = 360f * fraction,
                        useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
            }
            Text(
                stringResource(R.string.stats_week_fraction, done, response.target),
                Modifier.padding(Dash.pad),
                style = MaterialTheme.typography.headlineLarge,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
            DashSectionTitle(stringResource(R.string.kraft_week_title))
            if (current?.metTarget == true) {
                Text(
                    stringResource(R.string.kraft_week_goal_reached),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            current?.let { SecondaryCounts(it) }
        }
    }
}

/** Bars of strength sessions per week, oldest left, with the dashed target line. Empty weeks: no bars. */
@Composable
fun WeekBars(
    response: WeeksResponse,
    background: Color = MaterialTheme.colorScheme.surface,
) {
    // The stats screen loads a year for the heatmap; the chart is the last 8 like iOS (`suffix(8)`).
    val weeks = response.weeks.takeLast(CHART_WEEKS)
    val labels = weeks.map { stringResource(R.string.stats_week_label, it.isoWeekNumber()) }
    val summary =
        weeks.withIndex().joinToString("; ") { (index, week) ->
            "${labels[index]}: ${week.strengthSessions}"
        }
    Column(
        Modifier.padding(vertical = Dash.gap),
        verticalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            DashSectionTitle(stringResource(R.string.kraft_last_weeks_title))
            Text(
                stringResource(R.string.stats_target_line, response.target),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SessionBars(weeks, response.target, summary, background)
        WeekAxis(labels)
    }
}

@Composable
private fun SessionBars(
    weeks: List<WeekStat>,
    target: Int,
    summary: String,
    background: Color,
) {
    val accent = dashColors().kraft
    val line = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary },
        contentAlignment = Alignment.BottomCenter,
    ) {
        val top = maxOf(target, weeks.maxOfOrNull { it.strengthSessions } ?: 0, 1)
        val unit = CHART_HEIGHT / top
        Canvas(Modifier.fillMaxWidth().height(CHART_HEIGHT)) {
            val y = size.height - size.height * target / top
            drawLine(
                line,
                Offset(0f, y),
                Offset(size.width, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(DASH_ON, DASH_OFF), 0f),
            )
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = CHART_HEIGHT),
            verticalAlignment = Alignment.Bottom,
        ) {
            weeks.forEachIndexed { index, week ->
                val current = index == weeks.lastIndex
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        week.strengthSessions.toString(),
                        Modifier.padding(bottom = Dash.row).background(background).padding(horizontal = Dash.unit),
                        color = if (current) MaterialTheme.colorScheme.primary else line,
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    )
                    Spacer(
                        Modifier
                            .fillMaxWidth(BAR_FILL)
                            .height(unit * week.strengthSessions)
                            .background(if (current) accent else line, RoundedCornerShape(5.dp)),
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekAxis(labels: List<String>) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val compact = LocalDensity.current.fontScale > COMPACT_AXIS_SCALE
        labels.forEachIndexed { index, label ->
            if (!compact || index == 0 || index == labels.lastIndex) {
                Text(
                    label,
                    if (compact) Modifier else Modifier.weight(1f).padding(horizontal = Dash.unit),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun SecondaryCounts(week: WeekStat) {
    Text(
        stringResource(R.string.stats_secondary, week.bikeSessions, week.swimSessions),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun ProgressRow(
    progress: ExerciseProgress,
    onOpen: (ExerciseProgress) -> Unit,
) {
    val res = LocalResources.current
    val best = progress.lastBest
    CardListItem(
        headlineContent = { Text(progress.exerciseDisplayName) },
        supportingContent = {
            val last =
                best.durationS?.let { stringResource(R.string.stats_last_hold, it) }
                    ?: stringResource(R.string.stats_last_best, kg(best.weightKg, currentLocale()), best.reps)
            val e1rm =
                progress.lastE1rmKg
                    ?.let {
                        "\n" + stringResource(R.string.stats_e1rm, kg(it, currentLocale()))
                    }.orEmpty()
            Text(last + "\n" + progress.suggestion.label(res) + e1rm)
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { onOpen(progress) },
    )
}

@Composable
internal fun MuscleRow(
    summary: MuscleSummary,
    modifier: Modifier = Modifier,
) {
    val average = summary.averageSets
    CardListItem(
        headlineContent = { Text(stringResource(summary.muscle.label())) },
        supportingContent = {
            Text(
                if (average == null) {
                    stringResource(R.string.stats_muscle_sets, sets(summary.currentSets, currentLocale()))
                } else {
                    stringResource(
                        R.string.stats_muscle_sets_average,
                        sets(summary.currentSets, currentLocale()),
                        sets(average, currentLocale()),
                    )
                },
            )
        },
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
    )
}

/** A Material list row on a transparent card surface. */
@Composable
private fun CardListItem(
    headlineContent: @Composable () -> Unit,
    supportingContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    ListItem(
        headlineContent = headlineContent,
        supportingContent = supportingContent,
        trailingContent = trailingContent,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier,
    )
}

/** Fractional sets (secondary muscles count half) at one decimal, as sent. */
internal fun sets(
    value: Double,
    locale: Locale = Locale.getDefault(),
): String = String.format(locale, "%.1f", value)
