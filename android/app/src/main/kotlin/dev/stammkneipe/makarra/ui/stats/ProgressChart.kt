package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseHistory
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.kraftSegmentColors
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.training.kg

/** Sessions on the chart, newest first from the server; iOS `KraftStats.progressPoints` uses 12. */
internal const val PROGRESS_POINTS = 12

private val CHART_HEIGHT = 140.dp
private val POINT_RADIUS = 4.dp
private val LINE_WIDTH = 2.dp

/** What the chart plots: the heaviest set's weight or the server's e1RM (iOS `ProgressMetric`). */
enum class ProgressMetric(
    val label: Int,
) {
    Heaviest(R.string.stats_metric_heaviest),
    E1rm(R.string.stats_metric_e1rm),
}

/** One session on the chart; [e1rmKg] is the server's estimate, null when it sent none. */
data class ProgressPoint(
    val sessionId: String,
    val date: String,
    val weightKg: Double,
    val reps: Int,
    val e1rmKg: Double?,
) {
    fun value(metric: ProgressMetric): Double? =
        when (metric) {
            ProgressMetric.Heaviest -> weightKg
            ProgressMetric.E1rm -> e1rmKg
        }
}

/**
 * The heaviest working set of the latest [limit] sessions, oldest first, as iOS `KraftStats.progressPoints`.
 * The sets and the e1RM are the server's; nothing is summed or estimated here. Warm-ups are a separate list.
 */
internal fun progressPoints(
    history: ExerciseHistory,
    limit: Int = PROGRESS_POINTS,
): List<ProgressPoint> =
    history.entries
        .take(limit)
        .mapNotNull { entry ->
            heaviestSet(entry.sets)?.let { set ->
                ProgressPoint(entry.sessionId, entry.performedOn.iso, set.weightKg, set.reps, entry.e1rm?.e1rmKg)
            }
        }.reversed()

/** The heaviest set; on equal weight the one with more reps. */
internal fun heaviestSet(sets: List<SetEntry>): SetEntry? {
    val order = compareBy<SetEntry>({ it.weightKg }, { it.reps })
    return sets.maxWithOrNull(order)
}

/** "Verlauf": the metric switch over the line chart, at the top of the exercise detail (iOS `ProgressionCard`). */
@Composable
internal fun ProgressChartCard(points: List<ProgressPoint>) {
    if (points.isEmpty()) return
    var metric by rememberSaveable { mutableStateOf(ProgressMetric.Heaviest) }
    Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ProgressMetric.entries.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option == metric,
                    onClick = { metric = option },
                    shape = SegmentedButtonDefaults.itemShape(index, ProgressMetric.entries.size),
                    colors = kraftSegmentColors(),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(option.label)) }
            }
        }
        ProgressLine(points, metric)
    }
}

@Composable
private fun ProgressLine(
    points: List<ProgressPoint>,
    metric: ProgressMetric,
) {
    val color = dashColors().kraft
    val plotted = points.mapNotNull { point -> point.value(metric)?.let { point to it } }
    val title = stringResource(metric.label)
    val locale = currentLocale()
    val values =
        plotted.map { (point, value) ->
            point.date + ": " + stringResource(R.string.stats_kg, kg(value, locale))
        }
    val summary = values.joinToString("; ")
    if (plotted.isEmpty()) {
        Text(stringResource(R.string.stats_chart_empty), style = MaterialTheme.typography.bodyMedium)
        return
    }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(CHART_HEIGHT)
            .semantics { contentDescription = "$title: $summary" },
    ) {
        val numbers = plotted.map { it.second }
        val low = numbers.min()
        val high = numbers.max()
        val span = (high - low).takeIf { it > 0 } ?: 1.0
        val inset = POINT_RADIUS.toPx() * 2
        val step = if (plotted.size > 1) (size.width - 2 * inset) / (plotted.size - 1) else 0f
        val offsets =
            numbers.mapIndexed { index, value ->
                val x = if (plotted.size > 1) inset + index * step else size.width / 2
                val y = inset + (size.height - 2 * inset) * (1 - ((value - low) / span).toFloat())
                Offset(x, y)
            }
        val path = Path()
        offsets.forEachIndexed { index, offset ->
            if (index == 0) path.moveTo(offset.x, offset.y) else path.lineTo(offset.x, offset.y)
        }
        drawPath(path, color, style = Stroke(width = LINE_WIDTH.toPx()))
        offsets.forEach { drawCircle(color, POINT_RADIUS.toPx(), it) }
    }
}
