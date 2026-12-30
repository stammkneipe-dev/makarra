package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Weekday
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun currentLocale(): Locale = LocalConfiguration.current.locales[0] ?: Locale.GERMAN

/** `Mittwoch, 9. Dez.` in the app language; a date the server sent malformed shows as its ISO text. */
internal fun dayTitle(
    date: CalendarDate,
    locale: Locale,
): String =
    try {
        LocalDate.parse(date.iso).format(DateTimeFormatter.ofPattern("EEEE, d. MMM", locale))
    } catch (ignored: DateTimeParseException) {
        date.iso
    }

internal fun weekdayShort(
    day: Weekday,
    locale: Locale,
): String = DayOfWeek.of(day).getDisplayName(TextStyle.SHORT, locale)

internal fun weekdayLong(
    day: Weekday,
    locale: Locale,
): String = DayOfWeek.of(day).getDisplayName(TextStyle.FULL, locale)

/** One chip per ISO weekday 1…7; only those values can be selected. TalkBack reads the full day name. */
@Composable
fun WeekdayChips(
    selected: Set<Weekday>,
    onToggle: (Weekday) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = currentLocale()
    WeekdayGrid(modifier) { day, label, cell ->
        val name = weekdayLong(day, locale)
        val checked = day in selected
        Surface(
            checked = checked,
            onCheckedChange = { onToggle(day) },
            shape = Dash.controlRadius,
            color = if (checked) dashColors().kraftFill else MaterialTheme.colorScheme.surface,
            contentColor = if (checked) Color.White else MaterialTheme.colorScheme.onSurface,
            border = if (checked) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = cell.semantics { contentDescription = name },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Some locales (e.g. Arabic) use full words even for SHORT. Keep whole labels and touch targets. */
@Composable
internal fun WeekdayGrid(
    modifier: Modifier = Modifier,
    cell: @Composable (Weekday, String, Modifier) -> Unit,
) {
    val locale = currentLocale()
    val days = Weekdays.all.associateWith { weekdayShort(it, locale).removeSuffix(".") }
    val minimum = maxOf(Dash.touchTarget, widestPlanLabel(days.values) + Dash.row)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val capacity = ((maxWidth + Dash.unit) / (minimum + Dash.unit)).toInt().coerceAtLeast(1)
        val rows = (days.size + capacity - 1) / capacity
        val columns = (days.size + rows - 1) / rows
        Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
            days.entries.chunked(columns).forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dash.unit)) {
                    line.forEach { (day, label) ->
                        cell(day, label, Modifier.weight(1f).heightIn(min = Dash.touchTarget))
                    }
                }
            }
        }
    }
}
