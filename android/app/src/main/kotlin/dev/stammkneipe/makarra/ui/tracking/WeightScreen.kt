package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import dev.stammkneipe.makarra.model.TrendPoint
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle

/** #163: the server's 26-week trend, then the weigh-ins. Rows of a [androidx.compose.foundation.lazy.LazyColumn]. */
internal fun LazyListScope.weightPage(
    state: WeightState,
    actions: WeightActions,
) {
    item {
        TextButton(onClick = actions::add, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
            Text(stringResource(R.string.weight_add))
        }
    }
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
    when (val entries = state.entries) {
        Load.Loading -> item { Spinner() }
        is Load.Failed -> item { StatusText(FormStatus.Failed(entries.failure)) }
        is Load.Ready ->
            if (entries.value.isEmpty()) {
                item { Muted(stringResource(R.string.weight_empty)) }
            } else {
                items(entries.value, key = { "weight-${it.id}" }) { entry -> WeighInRow(entry, actions) }
            }
    }
}

/** The latest weight, the chart of [TrendResponse.points], and the server's window delta and slope. */
@Composable
private fun TrendCard(trend: TrendResponse) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            trend.latest?.let { latest ->
                Text(
                    stringResource(R.string.weight_kg, oneDecimal(latest.weightKg)),
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            TrendChart(trend.points)
            trend.windowDeltaKg?.let {
                Chip(stringResource(R.string.weight_window_delta, signedOneDecimal(it)))
            }
            trend.slopeKgPerWeek?.let {
                Chip(stringResource(R.string.weight_slope, signedOneDecimal(it)))
            }
        }
    }
}

/** A line through the server's points, oldest left. No points is an empty chart (#163: `latest` may be null). */
@Composable
internal fun TrendChart(points: List<TrendPoint>) {
    val line = MaterialTheme.colorScheme.primary
    val description = stringResource(R.string.weight_chart, points.size)
    Canvas(Modifier.fillMaxWidth().height(160.dp).semantics { contentDescription = description }) {
        val kgs = points.map { it.weightKg }
        val low = kgs.minOrNull() ?: return@Canvas
        val high = kgs.maxOrNull() ?: return@Canvas
        val span = (high - low).takeIf { it > 0.0 } ?: 1.0
        val stepX = if (points.size > 1) size.width / (points.size - 1) else 0f

        fun at(index: Int): Offset {
            val y = size.height * (1f - ((kgs[index] - low) / span).toFloat())
            return Offset(if (points.size > 1) index * stepX else size.width / 2, y)
        }
        if (points.size == 1) {
            drawCircle(line, radius = 4.dp.toPx(), center = at(0))
            return@Canvas
        }
        val path =
            Path().apply {
                moveTo(at(0).x, at(0).y)
                for (i in 1 until points.size) lineTo(at(i).x, at(i).y)
            }
        drawPath(path, line, style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
private fun Chip(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun WeighInRow(
    entry: Bodyweight,
    actions: WeightActions,
) {
    val day = dayTitle(entry.measuredOn, currentLocale())
    ListItem(
        overlineContent = { Text(day) },
        headlineContent = { Text(stringResource(R.string.weight_kg, oneDecimal(entry.weightKg))) },
        supportingContent = entry.notes?.let { notes -> { Text(notes, maxLines = 2) } },
        trailingContent = {
            IconButton(onClick = { actions.delete(entry) }) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.weight_delete, day),
                )
            }
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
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
