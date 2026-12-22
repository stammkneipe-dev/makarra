package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle

/** #163: the server's 26-week trend, then the weigh-ins. Rows of a [androidx.compose.foundation.lazy.LazyColumn]. */
internal fun LazyListScope.weightPage(
    state: WeightState,
    actions: WeightActions,
) {
    if (state.offline) item { Muted(stringResource(R.string.tracking_offline_list)) }
    state.failure?.let { failure ->
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { StatusText(FormStatus.Failed(failure)) }
                TextButton(onClick = actions::dismissFailure, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.tracking_ok))
                }
            }
        }
    }
    state.trend?.let { trend -> item { TrendCard(trend) } }
    item { DashSectionTitle(stringResource(R.string.weight_list_title)) }
    when (val entries = state.entries) {
        Load.Loading -> item { Spinner() }
        is Load.Failed -> item { StatusText(FormStatus.Failed(entries.failure)) }
        is Load.Ready ->
            if (entries.value.isEmpty()) {
                item {
                    DashCard {
                        Muted(stringResource(R.string.weight_empty))
                        TextButton(onClick = actions::add, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                            Text(stringResource(R.string.weight_add))
                        }
                    }
                }
            } else {
                items(entries.value, key = { "weight-${it.id}" }) { entry ->
                    DashCard { WeighInRow(entry, actions) }
                }
            }
    }
}

/** The latest weight, the chart of [TrendResponse.points], and the server's window delta and slope. */
@Composable
private fun TrendCard(trend: TrendResponse) {
    val colors = dashColors()
    DashCard {
        trend.latest?.let { latest ->
            Text(
                stringResource(R.string.weight_kg, oneDecimal(latest.weightKg, currentLocale())),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
        TrendChart(
            trend.points.map { it.weightKg },
            stringResource(R.string.weight_chart, trend.points.size),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            trend.windowDeltaKg?.let {
                Chip(stringResource(R.string.weight_window_delta, signedOneDecimal(it, currentLocale())))
            }
            trend.slopeKgPerWeek?.let {
                Chip(stringResource(R.string.weight_slope, signedOneDecimal(it, currentLocale())))
            }
        }
    }
}

/** A line through the server's values, oldest left. No values is an empty chart (#163: `latest` may be null). */
@Composable
internal fun TrendChart(
    values: List<Double>,
    description: String,
) {
    val line = MaterialTheme.colorScheme.tertiary
    Canvas(Modifier.fillMaxWidth().height(160.dp).semantics { contentDescription = description }) {
        val low = values.minOrNull() ?: return@Canvas
        val high = values.maxOrNull() ?: return@Canvas
        val padSpan = ((high - low).takeIf { it > 0.0 } ?: 1.0) * DOMAIN_PAD_FRACTION
        val span = (high - low).takeIf { it > 0.0 } ?: 1.0
        val stepX = if (values.size > 1) size.width / (values.size - 1) else 0f

        fun at(index: Int): Offset {
            val y = size.height * (1f - (((values[index] - low) + padSpan) / (span + 2 * padSpan)).toFloat())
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
        drawPath(area, line.copy(alpha = TREND_AREA_ALPHA))
        drawPath(path, line, style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
private fun Chip(text: String) {
    Surface(shape = Dash.chipRadius, color = MaterialTheme.colorScheme.tertiaryContainer) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Dash.row, vertical = Dash.unit),
        )
    }
}

@Composable
private fun WeighInRow(
    entry: Bodyweight,
    actions: WeightActions,
) {
    val day = dayTitle(entry.measuredOn, currentLocale())
    ListItem(
        overlineContent = { Text(day) },
        headlineContent = { Text(stringResource(R.string.weight_kg, oneDecimal(entry.weightKg, currentLocale()))) },
        supportingContent = entry.notes?.let { notes -> { Text(notes, maxLines = 2) } },
        trailingContent = {
            IconButton(onClick = { actions.delete(entry) }) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.weight_delete, day),
                )
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = Dash.touchTarget)
                .clickable(role = Role.Button) { actions.edit(entry) },
    )
}

/** Create or edit one weigh-in. Editing keeps the day; the server owns which row holds it. */
@Composable
fun WeightSheet(
    form: WeightForm,
    today: CalendarDate,
    onChange: ((WeightForm) -> WeightForm) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    val title = if (form.editing == null) R.string.weight_new else R.string.weight_edit
    FormScaffold(title, form.status, onSave, onBack) {
        if (form.editing == null) {
            DateField(form.date, today) { day -> onChange { it.copy(date = day) } }
        } else {
            Text(dayTitle(form.date, currentLocale()), style = MaterialTheme.typography.titleMedium)
        }
        OutlinedTextField(
            value = form.kg,
            onValueChange = { text -> onChange { it.copy(kg = text.take(KG_TEXT_MAX)) } },
            label = { Text(stringResource(R.string.weight_field_kg)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        NotesField(form.notes) { text -> onChange { it.copy(notes = text) } }
    }
}

private const val KG_TEXT_MAX = 6

/** The trend area fill opacity (design-tokens: stahl at 35%). */
private const val TREND_AREA_ALPHA = 0.35f

/** Chart domain padding as a fraction of the value span, so endpoints do not touch the edges. */
private const val DOMAIN_PAD_FRACTION = 0.1

internal fun weightActions(model: WeightViewModel) =
    object : WeightActions {
        override fun add() = model.open(null)

        override fun edit(entry: Bodyweight) = model.open(entry)

        override fun delete(entry: Bodyweight) = model.startDelete(entry.id)

        override fun dismissFailure() = model.dismissFailure()
    }
