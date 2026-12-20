package dev.stammkneipe.makarra.ui.planning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.SeriesEntry
import dev.stammkneipe.makarra.model.SeriesPreview
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun shortDay(
    day: dev.stammkneipe.makarra.model.CalendarDate,
    locale: Locale,
): String =
    try {
        LocalDate.parse(day.iso).format(DateTimeFormatter.ofPattern("EEE, d.", locale))
    } catch (ignored: java.time.format.DateTimeParseException) {
        day.iso
    }

/** Entries, creations, conflicts, and counts of one preview, shared by the sheet and the editor. */
@Composable
internal fun SeriesPreviewRows(preview: SeriesPreview) {
    val locale = currentLocale()
    preview.entries.forEach { entry -> SeriesEntryRow(entry, locale) }
    preview.creates.forEach { create ->
        Text(
            stringResource(R.string.plan_preview_create, shortDay(create.plannedOn, locale), create.title),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    preview.conflicts.forEach { conflict ->
        Text(
            stringResource(R.string.plan_preview_conflict, shortDay(conflict.targetOn, locale)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
    preview.summary?.let { summary ->
        Text(
            stringResource(
                R.string.plan_preview_counts,
                summary.move,
                summary.edit,
                summary.skip,
                summary.keep,
                summary.create,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SeriesEntryRow(
    entry: SeriesEntry,
    locale: Locale,
) {
    val text =
        if (entry.skips) {
            stringResource(R.string.plan_preview_skip, shortDay(entry.fromOn, locale), entry.title)
        } else if (entry.moves) {
            stringResource(
                R.string.plan_preview_move,
                shortDay(entry.fromOn, locale),
                shortDay(entry.toOn, locale),
                entry.title,
            )
        } else {
            stringResource(
                R.string.plan_preview_keep,
                shortDay(entry.fromOn, locale),
                entry.title,
                stringResource(entry.reasonText()),
            )
        }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (entry.moves) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun SeriesEntry.reasonText(): Int =
    when (reason) {
        "today" -> R.string.plan_reason_today
        "started" -> R.string.plan_reason_started
        "edited" -> R.string.plan_reason_edited
        "status" -> R.string.plan_reason_status
        "unchanged" -> R.string.plan_reason_unchanged
        "weekday_changed" -> R.string.plan_reason_weekday
        "exercise_changed" -> R.string.plan_reason_exercise
        "explicit" -> R.string.plan_reason_explicit
        "past" -> R.string.plan_reason_past
        else -> R.string.plan_reason_other
    }
