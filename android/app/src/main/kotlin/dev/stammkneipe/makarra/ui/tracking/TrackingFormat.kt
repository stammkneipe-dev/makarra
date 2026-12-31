package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import java.util.Locale

/** One decimal at most, as the server sent it: `82.5`, `-0.3`. No further rounding (#163 step 1). */
internal fun oneDecimal(
    value: Double,
    locale: Locale = Locale.getDefault(),
): String = String.format(locale, "%.1f", value)

/** `+0.4` or `-1.2`; the sign says the direction. */
internal fun signedOneDecimal(
    value: Double,
    locale: Locale = Locale.getDefault(),
): String = (if (value > 0) "+" else "") + oneDecimal(value, locale)

/** The picker works in UTC midnight milliseconds; a calendar day maps to its UTC midnight. */
internal fun utcMillis(date: CalendarDate): Long? =
    try {
        LocalDate
            .parse(date.iso)
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
    } catch (ignored: DateTimeParseException) {
        null
    }

internal fun dateOfUtcMillis(millis: Long): CalendarDate =
    CalendarDate(
        Instant
            .ofEpochMilli(millis)
            .atZone(ZoneOffset.UTC)
            .toLocalDate()
            .toString(),
    )

/** The day of a form: a button with the day, opening a date picker that allows no day after [today]. */
@Composable
internal fun DateField(
    date: CalendarDate,
    today: CalendarDate,
    onPick: (CalendarDate) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.tracking_field_date)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(Dash.controlRadius)
            .clickable(role = Role.Button, onClickLabel = label) { open = true }
            .heightIn(min = Dash.largeTarget),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dash.row),
            ) {
                Muted(label)
                Icon(
                    painterResource(R.drawable.ic_gym_edit),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(dayTitle(date, currentLocale()), style = MaterialTheme.typography.titleMedium)
        }
        TrackingPlate()
    }
    if (open) TrackingDateDialog(date, today, onDismiss = { open = false }, onPick = onPick)
}

@Composable
internal fun FixedEntry(
    day: String,
    kind: String? = null,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
            Text(day, style = MaterialTheme.typography.titleMedium)
            if (kind != null) Muted(kind)
        }
        TrackingPlate()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackingDateDialog(
    date: CalendarDate,
    today: CalendarDate,
    onDismiss: () -> Unit,
    onPick: (CalendarDate) -> Unit,
) {
    val latest = utcMillis(today) ?: Long.MAX_VALUE
    val picker =
        rememberDatePickerState(
            initialSelectedDateMillis = utcMillis(date),
            selectableDates =
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= latest
                },
        )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let { onPick(dateOfUtcMillis(it)) }
                onDismiss()
            }) { Text(stringResource(R.string.tracking_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.tracking_cancel)) }
        },
    ) { DatePicker(picker) }
}
