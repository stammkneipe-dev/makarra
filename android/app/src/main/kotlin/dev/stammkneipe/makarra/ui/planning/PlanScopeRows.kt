package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.ui.Dash
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "14.–20. Dez." for a scope row, or "28. Dez.–3. Jan." across a month. */
private fun weekDates(
    start: CalendarDate,
    end: CalendarDate,
    locale: Locale,
): String =
    try {
        val format = DateTimeFormatter.ofPattern("d. MMM", locale)
        "${LocalDate.parse(start.iso).format(format)} – ${LocalDate.parse(end.iso).format(format)}"
    } catch (ignored: java.time.format.DateTimeParseException) {
        "${start.iso} – ${end.iso}"
    }

/**
 * The explicit reach of the change: "Nur diese Woche (14.–20. Dez.)" and "Dauerhaft". The week row
 * exists only when the server has `week_scope`; there is no unchecked box that means permanent.
 */
@Composable
internal fun ScopeRows(
    adjust: AdjustDraft,
    locale: Locale,
    onScope: (SeriesScope) -> Unit,
) {
    Text(stringResource(R.string.plan_scope_title), style = MaterialTheme.typography.titleMedium)
    ScopeRow(
        selected = adjust.scope == SeriesScope.Week,
        enabled = adjust.canWeekScope,
        title = stringResource(R.string.plan_scope_week, weekDates(adjust.weekStart, adjust.weekEnd, locale)),
        hint = stringResource(R.string.plan_scope_week_hint),
        onChoose = { onScope(SeriesScope.Week) },
    )
    ScopeRow(
        selected = adjust.scope == SeriesScope.Permanent,
        enabled = true,
        title = stringResource(R.string.plan_scope_permanent),
        hint = stringResource(R.string.plan_scope_permanent_hint),
        onChoose = { onScope(SeriesScope.Permanent) },
    )
    if (!adjust.canWeekScope) {
        Text(
            stringResource(R.string.plan_week_no_capability),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * When fewer days are chosen for one week, the last units have no target: the user names the ones to
 * leave out, and they are skipped (no move, no program progress) instead of silently doubled.
 */
@Composable
internal fun SkipRows(
    adjust: AdjustDraft,
    locale: Locale,
    onSkip: (String) -> Unit,
) {
    val series = adjust.current ?: return
    val reducing = adjust.scope == SeriesScope.Week && adjust.canWeekScope && adjust.days.size < series.days.size
    val candidates = adjust.week.ofSeries(series).filter { it.status == PlanStatus.Planned }
    if (!reducing || candidates.isEmpty()) return
    Text(stringResource(R.string.plan_skip_title), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(R.string.plan_skip_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    candidates.forEach { plan ->
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Dash.touchTarget)
                .selectable(
                    selected = plan.id in adjust.skips,
                    role = Role.Checkbox,
                ) { onSkip(plan.id) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = plan.id in adjust.skips, onCheckedChange = null)
            Column(Modifier.padding(start = Dash.row)) {
                Text(chipLabel(plan.plannedOn, locale))
                Text(
                    plan.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ScopeRow(
    selected: Boolean,
    enabled: Boolean,
    title: String,
    hint: String,
    onChoose: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dash.touchTarget)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton) { onChoose() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.padding(start = Dash.row)) {
            Text(title)
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
