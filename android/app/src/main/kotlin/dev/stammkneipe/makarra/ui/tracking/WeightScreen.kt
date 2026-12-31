package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalTitle
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle

internal fun LazyListScope.weightPage(
    state: WeightState,
    actions: WeightActions,
) {
    if (state.offline) item { TrackingNotice(stringResource(R.string.tracking_offline_list)) }
    state.failure?.let { failure ->
        item { TrackingNotice(failure.trackingText(), actions::dismissFailure, error = true) }
    }
    val entries = state.entries
    val trend = state.trend
    val empty = entries is Load.Ready && entries.value.isEmpty()
    if (trend != null && (trend.latest != null || trend.points.isNotEmpty())) {
        item { WeightTrend(trend) }
    } else if (empty) {
        item { TrackingEmpty(R.string.tracking_page_weight, R.string.weight_empty) }
    }
    item { TrackingAction(if (empty) R.string.weight_add else R.string.tracking_add_entry, actions::add) }
    if (entries is Load.Ready && entries.value.isNotEmpty()) {
        item { JournalTitle(stringResource(R.string.weight_list_title)) }
    }
    when (entries) {
        Load.Loading -> item { TrackingLoading() }
        is Load.Failed -> item { TrackingNotice(entries.failure.trackingText(), error = true) }
        is Load.Ready ->
            items(entries.value, key = { "weight-${it.id}" }) { entry ->
                val day = dayTitle(entry.measuredOn, currentLocale())
                BodyEntry(
                    entry =
                        BodyReading(
                            day = day,
                            value = stringResource(R.string.weight_kg, oneDecimal(entry.weightKg, currentLocale())),
                            notes = entry.notes,
                        ),
                    deleteLabel = stringResource(R.string.weight_delete, day),
                    onEdit = { actions.edit(entry) },
                    onDelete = { actions.delete(entry) },
                )
            }
    }
}

@Composable
private fun WeightTrend(trend: TrendResponse) {
    val locale = currentLocale()
    BodyTrend(
        title = trend.latest?.let { dayTitle(it.measuredOn, locale) } ?: stringResource(R.string.tracking_page_weight),
        latest = trend.latest?.let { stringResource(R.string.weight_kg, oneDecimal(it.weightKg, locale)) },
        values = trend.points.map { it.weightKg },
        description = stringResource(R.string.weight_chart, trend.points.size),
        statistics =
            listOfNotNull(
                trend.windowDeltaKg?.let { stringResource(R.string.weight_window_delta, trendChange(it)) },
                trend.slopeKgPerWeek?.let { stringResource(R.string.weight_slope, trendChange(it)) },
            ),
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
        JournalPanel {
            if (form.editing == null) {
                DateField(form.date, today) { day -> onChange { it.copy(date = day) } }
            } else {
                FixedEntry(dayTitle(form.date, currentLocale()))
            }
            NumberField(form.kg, R.string.weight_field_kg, KeyboardType.Decimal, KG_TEXT_MAX) { text ->
                onChange { it.copy(kg = text) }
            }
        }
        NotesField(form.notes) { text -> onChange { it.copy(notes = text) } }
    }
}

private const val KG_TEXT_MAX = 6

internal fun weightActions(model: WeightViewModel) =
    object : WeightActions {
        override fun add() = model.open(null)

        override fun edit(entry: Bodyweight) = model.open(entry)

        override fun delete(entry: Bodyweight) = model.startDelete(entry.id)

        override fun dismissFailure() = model.dismissFailure()
    }
