package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.currentLocale

/** Keep the sign attached to the leading edge of a number embedded in an RTL sentence. */
@Composable
internal fun trendChange(value: Double): String {
    val number = signedOneDecimal(value, currentLocale())
    return if (LocalLayoutDirection.current == LayoutDirection.Rtl) "\u2066$number\u2069" else number
}

@Composable
internal fun BodyTrend(
    title: String,
    latest: String?,
    values: List<Double>,
    description: String,
    statistics: List<String>,
) {
    JournalPanel {
        TrackingLead(title, latest)
        if (values.isNotEmpty()) TrendChart(values, description)
        TrackingFacts(statistics)
    }
}

internal data class BodyReading(
    val day: String,
    val value: String,
    val notes: String?,
    val kind: String? = null,
)

@Composable
internal fun BodyEntry(
    entry: BodyReading,
    deleteLabel: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier
                .weight(1f)
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.history_edit),
                    onClick = onEdit,
                ).heightIn(min = Dash.touchTarget),
            verticalArrangement = Arrangement.spacedBy(Dash.unit, Alignment.CenterVertically),
        ) {
            TrackingValue(entry.kind ?: entry.day, entry.value)
            if (entry.kind != null) Muted(entry.day)
            if (!entry.notes.isNullOrBlank()) {
                Text(
                    entry.notes,
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(Dash.touchTarget)) {
            Icon(
                painterResource(R.drawable.ic_delete),
                contentDescription = deleteLabel,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    HorizontalDivider(color = dashColors().hairline)
}

/** Server points run from oldest to newest, left to right. */
@Composable
private fun TrendChart(
    values: List<Double>,
    description: String,
) {
    val line = MaterialTheme.colorScheme.tertiary
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(88.dp)
            .padding(horizontal = Dash.unit)
            .semantics { contentDescription = description },
    ) {
        val low = values.minOrNull() ?: return@Canvas
        val high = values.maxOrNull() ?: return@Canvas
        val span = high - low
        val padSpan = span * DOMAIN_PAD_FRACTION
        val stepX = if (values.size > 1) size.width / (values.size - 1) else 0f

        fun at(index: Int): Offset {
            val fraction = if (span == 0.0) MIDLINE else (values[index] - low + padSpan) / (span + 2 * padSpan)
            val y = size.height * (1f - fraction.toFloat())
            return Offset(if (values.size > 1) index * stepX else size.width / 2, y)
        }
        if (values.size == 1) {
            drawCircle(line, radius = 4.dp.toPx(), center = at(0))
            return@Canvas
        }
        val path =
            Path().apply {
                moveTo(at(0).x, at(0).y)
                for (i in 1 until values.size) lineTo(at(i).x, at(i).y)
            }
        val area =
            Path().apply {
                addPath(path)
                lineTo(at(values.lastIndex).x, size.height)
                lineTo(at(0).x, size.height)
                close()
            }
        drawPath(area, Brush.verticalGradient(listOf(line.copy(alpha = TREND_AREA_ALPHA), Color.Transparent)))
        drawPath(path, line, style = Stroke(width = 2.dp.toPx()))
        drawCircle(line, radius = Dash.unit.toPx(), center = at(values.lastIndex))
    }
}

/** The trend area fill opacity (design-tokens: stahl at 35%). */
private const val TREND_AREA_ALPHA = 0.35f

/** Chart domain padding as a fraction of the value span, so endpoints do not touch the edges. */
private const val DOMAIN_PAD_FRACTION = 0.1
private const val MIDLINE = 0.5
