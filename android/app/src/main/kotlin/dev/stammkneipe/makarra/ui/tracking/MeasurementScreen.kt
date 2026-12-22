package dev.stammkneipe.makarra.ui.tracking

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Measurement
import dev.stammkneipe.makarra.model.MeasurementTrend
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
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

/** #287: the kind picker, the server trend, and the measurement list. Rows of a LazyColumn. */
internal fun LazyListScope.measurementPage(
    state: MeasurementState,
    actions: MeasurementActions,
) {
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
    item { KindPicker(state.kind, actions::selectKind) }
    state.trend?.let { trend -> item { MeasurementTrendCard(trend) } }
    item { DashSectionTitle(stringResource(R.string.measurement_list_title)) }
    when (val entries = state.entries) {
        Load.Loading -> item { Spinner() }
        is Load.Failed -> item { StatusText(FormStatus.Failed(entries.failure)) }
        is Load.Ready ->
            if (entries.value.isEmpty()) {
                item {
                    DashCard {
                        Muted(stringResource(R.string.measurement_empty))
                        TextButton(onClick = actions::add, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                            Text(stringResource(R.string.measurement_add))
                        }
                    }
                }
            } else {
                items(entries.value, key = { "measurement-${it.id}" }) { entry ->
                    DashCard { MeasurementRow(entry, actions) }
                }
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
        TextButton(onClick = { expanded = true }, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
            Text(stringResource(R.string.measurement_kind) + ": " + kindTitle(kind))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MeasurementKindUi.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.title)) },
                    onClick = {
                        expanded = false
                        onSelect(option.wire)
                    },
                )
            }
        }
    }
}

/** The latest value, the chart of the points, and the server's window delta and slope. */
@Composable
private fun MeasurementTrendCard(trend: MeasurementTrend) {
    DashCard {
        trend.latest?.let { latest ->
            Text(
                stringResource(R.string.measurement_cm, oneDecimal(latest.valueCm, currentLocale())),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
        TrendChart(
            trend.points.map { it.valueCm },
            stringResource(R.string.measurement_chart, trend.points.size),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            trend.windowDeltaCm?.let {
                MeasurementChip(
                    stringResource(
                        R.string.measurement_window_delta,
                        signedOneDecimal(it, currentLocale()),
                    ),
                )
            }
            trend.slopeCmPerWeek?.let {
                MeasurementChip(stringResource(R.string.measurement_slope, signedOneDecimal(it, currentLocale())))
            }
        }
    }
}

@Composable
private fun MeasurementChip(text: String) {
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
private fun MeasurementRow(
    entry: Measurement,
    actions: MeasurementActions,
) {
    val day = dayTitle(entry.measuredOn, currentLocale())
    ListItem(
        overlineContent = { Text(day) },
        headlineContent = {
            Text(
                kindTitle(entry.kind) + " · " +
                    stringResource(R.string.measurement_cm, oneDecimal(entry.valueCm, currentLocale())),
            )
        },
        supportingContent = entry.notes?.let { notes -> { Text(notes, maxLines = 2) } },
        trailingContent = {
            IconButton(onClick = { actions.delete(entry) }) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.measurement_delete, day),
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
        if (form.editing == null) {
            DateField(form.date, today) { day -> onChange { it.copy(date = day) } }
            KindPicker(form.kind) { kind -> onChange { it.copy(kind = kind) } }
        } else {
            Text(dayTitle(form.date, currentLocale()), style = MaterialTheme.typography.titleMedium)
            Text(kindTitle(form.kind), style = MaterialTheme.typography.titleMedium)
        }
        OutlinedTextField(
            value = form.value,
            onValueChange = { text -> onChange { it.copy(value = text.take(CM_TEXT_MAX)) } },
            label = { Text(stringResource(R.string.measurement_field_cm)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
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
