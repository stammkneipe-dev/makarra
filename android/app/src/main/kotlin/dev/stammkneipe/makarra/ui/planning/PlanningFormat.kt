package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Weekday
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
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Weekdays.all.forEach { day ->
            val name = weekdayLong(day, locale)
            FilterChip(
                selected = day in selected,
                onClick = { onToggle(day) },
                label = { Text(weekdayShort(day, locale), maxLines = 1) },
                // Brand fill with white text for a chosen day, as the onboarding chips (#392).
                colors =
                    FilterChipDefaults.filterChipColors(
                        selectedContainerColor = dashColors().kraftFill,
                        selectedLabelColor = Color.White,
                    ),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = name },
            )
        }
    }
}
