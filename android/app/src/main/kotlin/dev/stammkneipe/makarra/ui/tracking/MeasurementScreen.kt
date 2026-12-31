package dev.stammkneipe.makarra.ui.tracking

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Measurement
import dev.stammkneipe.makarra.model.MeasurementTrend
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalTitle
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle

/**
 * The body parts this app names. The server sends a plain string, so a newer kind from the
 * server still shows in the list under its raw name instead of breaking the screen.
 */
internal enum class MeasurementKindUi(
    val wire: String,
    @param:StringRes val title: Int,
) {
    Waist("waist", R.string.measurement_kind_waist),
    Chest("chest", R.string.measurement_kind_chest),
    Hips("hips", R.string.measurement_kind_hips),
    Neck("neck", R.string.measurement_kind_neck),
    Shoulders("shoulders", R.string.measurement_kind_shoulders),
    ArmLeft("arm_left", R.string.measurement_kind_arm_left),
    ArmRight("arm_right", R.string.measurement_kind_arm_right),
    ForearmLeft("forearm_left", R.string.measurement_kind_forearm_left),
    ForearmRight("forearm_right", R.string.measurement_kind_forearm_right),
    ThighLeft("thigh_left", R.string.measurement_kind_thigh_left),
    ThighRight("thigh_right", R.string.measurement_kind_thigh_right),
    CalfLeft("calf_left", R.string.measurement_kind_calf_left),
    CalfRight("calf_right", R.string.measurement_kind_calf_right),
}

/** What the measurements page can do, so it takes no ViewModel. */
interface MeasurementActions {
    fun add()

    fun edit(entry: Measurement)

    fun delete(entry: Measurement)

    fun dismissFailure()

    fun selectKind(kind: String)
}

@Composable
internal fun kindTitle(kind: String): String =
    MeasurementKindUi.entries
        .firstOrNull { it.wire == kind }
        ?.let { stringResource(it.title) }
        ?: kind

internal fun LazyListScope.measurementPage(
    state: MeasurementState,
    actions: MeasurementActions,
) {
    state.failure?.let { failure ->
        item { TrackingNotice(failure.trackingText(), actions::dismissFailure, error = true) }
    }
    item { KindPicker(state.kind, actions::selectKind) }
    val entries = state.entries
    val trend = state.trend?.takeIf { it.kind == state.kind }
    if (trend != null && (trend.latest != null || trend.points.isNotEmpty())) {
        item { MeasurementTrendCard(trend) }
    } else if (entries is Load.Ready && (entries.value.isEmpty() || trend != null)) {
        item { TrackingEmpty(R.string.tracking_page_measurements, R.string.measurement_empty) }
    }
    item { TrackingAction(R.string.measurement_add, actions::add) }
    if (entries is Load.Ready && entries.value.isNotEmpty()) {
        item { JournalTitle(stringResource(R.string.measurement_list_title)) }
    }
    when (entries) {
        Load.Loading -> item { TrackingLoading() }
        is Load.Failed -> item { TrackingNotice(entries.failure.trackingText(), error = true) }
        is Load.Ready ->
            items(entries.value, key = { "measurement-${it.id}" }) { entry ->
                val day = dayTitle(entry.measuredOn, currentLocale())
                val kind = kindTitle(entry.kind)
                BodyEntry(
                    entry =
                        BodyReading(
                            day = day,
                            value = stringResource(R.string.measurement_cm, oneDecimal(entry.valueCm, currentLocale())),
                            notes = entry.notes,
                            kind = kind,
                        ),
                    deleteLabel = stringResource(R.string.measurement_delete, day) + " · " + kind,
                    onEdit = { actions.edit(entry) },
                    onDelete = { actions.delete(entry) },
                )
            }
    }
}

@Composable
private fun KindPicker(
    kind: String,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(Dash.controlRadius)
                .clickable(role = Role.Button) { expanded = true }
                .heightIn(min = Dash.touchTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
        ) {
            Column(Modifier.weight(1f)) {
                Muted(stringResource(R.string.measurement_kind))
                Text(kindTitle(kind), style = MaterialTheme.typography.titleMedium)
            }
            Icon(painterResource(R.drawable.ic_expand), contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MeasurementKindUi.entries.forEach { option ->
                val active = option.wire == kind
                DropdownMenuItem(
                    text = { Text(stringResource(option.title), style = MaterialTheme.typography.bodyLarge) },
                    leadingIcon = { RadioButton(selected = active, onClick = null) },
                    modifier = Modifier.semantics { selected = active },
                    onClick = {
                        expanded = false
                        onSelect(option.wire)
                    },
                )
            }
        }
    }
}

@Composable
private fun MeasurementTrendCard(trend: MeasurementTrend) {
    val locale = currentLocale()
    BodyTrend(
        title = trend.latest?.let { dayTitle(it.measuredOn, locale) } ?: kindTitle(trend.kind),
        latest = trend.latest?.let { stringResource(R.string.measurement_cm, oneDecimal(it.valueCm, locale)) },
        values = trend.points.map { it.valueCm },
        description = stringResource(R.string.measurement_chart, trend.points.size),
        statistics =
            listOfNotNull(
                trend.windowDeltaCm?.let {
                    stringResource(R.string.measurement_window_delta, trendChange(it))
                },
                trend.slopeCmPerWeek?.let { stringResource(R.string.measurement_slope, trendChange(it)) },
            ),
    )
}

/** Create or edit one measurement; editing keeps the day and kind. */
@Composable
fun MeasurementSheet(
    form: MeasurementForm,
    today: CalendarDate,
    onChange: ((MeasurementForm) -> MeasurementForm) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    val title = if (form.editing == null) R.string.measurement_new else R.string.measurement_edit
    FormScaffold(title, form.status, onSave, onBack) {
        JournalPanel {
            if (form.editing == null) {
                DateField(form.date, today) { day -> onChange { it.copy(date = day) } }
                KindPicker(form.kind) { kind -> onChange { it.copy(kind = kind) } }
            } else {
                FixedEntry(dayTitle(form.date, currentLocale()), kindTitle(form.kind))
            }
            NumberField(form.value, R.string.measurement_field_cm, KeyboardType.Decimal, CM_TEXT_MAX) { text ->
                onChange { it.copy(value = text) }
            }
        }
        NotesField(form.notes) { text -> onChange { it.copy(notes = text) } }
    }
}

private const val CM_TEXT_MAX = 6

internal fun measurementActions(model: MeasurementViewModel) =
    object : MeasurementActions {
        override fun add() = model.open(null)

        override fun edit(entry: Measurement) = model.open(entry)

        override fun delete(entry: Measurement) = model.startDelete(entry.id)

        override fun dismissFailure() = model.dismissFailure()

        override fun selectKind(kind: String) = model.selectKind(kind)
    }
