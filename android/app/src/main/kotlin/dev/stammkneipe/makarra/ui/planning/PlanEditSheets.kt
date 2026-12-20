package dev.stammkneipe.makarra.ui.planning
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Weekday
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.kraftChipColors
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** One compact day for a date chip: "Do 14." in the app language. */
internal fun chipLabel(
    day: CalendarDate,
    locale: Locale,
): String =
    try {
        val date = LocalDate.parse(day.iso)
        val name = date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
        "$name ${date.dayOfMonth}."
    } catch (ignored: java.time.format.DateTimeParseException) {
        day.iso
    }

/**
 * "Verschieben" of one unit: a day in its week, then one confirming button that names the target.
 * The series is never part of this sheet; the note says the next unit keeps the original day.
 */
@OptIn(ExperimentalMaterial3Api::class) // ModalBottomSheet is still experimental in Material 3.
@Composable
fun PlanMoveSheet(
    move: MoveDraft,
    failure: ApiFailure?,
    onPick: (CalendarDate) -> Unit,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
) {
    val locale = currentLocale()
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dash.edge)
                .padding(bottom = Dash.section),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            Text(
                stringResource(R.string.plan_move_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                stringResource(R.string.plan_move_current, move.plan.title, dayTitle(move.plan.plannedOn, locale)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(stringResource(R.string.plan_move_new_date), style = MaterialTheme.typography.titleMedium)
            MoveDays(move, locale, onPick)
            failure?.let { FailureText(it) }
            move.blocked?.let {
                Text(
                    stringResource(R.string.plan_move_blocked),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                stringResource(R.string.plan_move_series_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MoveConfirm(move, locale, onConfirm)
            TextButton(
                onClick = onClose,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(R.string.programs_cancel)) }
        }
    }
}

@Composable
private fun MoveDays(
    move: MoveDraft,
    locale: Locale,
    onPick: (CalendarDate) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Dash.unit)) {
        items(move.targets) { day ->
            FilterChip(
                selected = day == move.date,
                onClick = { onPick(day) },
                label = { Text(chipLabel(day, locale)) },
                colors = kraftChipColors(),
                modifier = Modifier.heightIn(min = Dash.touchTarget),
            )
        }
    }
}

@Composable
private fun MoveConfirm(
    move: MoveDraft,
    locale: Locale,
    onConfirm: () -> Unit,
) {
    val target = move.date
    ProminentButton(
        onClick = onConfirm,
        enabled = target != null && target != move.plan.plannedOn && move.blocked == null && !move.sending,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
    ) {
        Text(
            if (target == null) {
                stringResource(R.string.plan_move_pick)
            } else {
                stringResource(R.string.plan_move_apply, chipLabel(target, locale))
            },
        )
    }
}

/** The sheet's taps; [submit] is the one button: preview, apply the shown preview, or the direct save. */
class PlanAdjustActions(
    val choose: (Int) -> Unit = {},
    val toggleDay: (Weekday) -> Unit = {},
    val weekOnly: (Boolean) -> Unit = {},
    val submit: () -> Unit = {},
    val close: () -> Unit = {},
)

/**
 * "Anpassen" of a series: which program or routine, its training days, then a preview with the
 * concrete affected units and conflicts before anything is written. "Nur diese Woche" sends
 * `week_start`, so the source's weekdays stay; without it the change is permanent.
 */
@OptIn(ExperimentalMaterial3Api::class) // ModalBottomSheet is still experimental in Material 3.
@Composable
fun PlanAdjustSheet(
    adjust: AdjustDraft,
    failure: ApiFailure?,
    actions: PlanAdjustActions,
) {
    ModalBottomSheet(onDismissRequest = actions.close) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dash.edge)
                .padding(bottom = Dash.section),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            Text(
                stringResource(R.string.plan_adjust_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            SeriesChoice(adjust, actions.choose)
            Text(stringResource(R.string.plan_adjust_days), style = MaterialTheme.typography.titleMedium)
            WeekdayChips(adjust.days, actions.toggleDay)
            failure?.let { FailureText(it) }
            if (adjust.canPreview) {
                if (adjust.canWeekScope) WeekOnlyRow(adjust.weekOnly, actions.weekOnly)
                AdjustPreview(adjust)
            } else {
                AdjustEffect(adjust)
            }
            AdjustButtons(adjust, actions.submit)
            TextButton(
                onClick = actions.close,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(R.string.programs_cancel)) }
        }
    }
}

@Composable
private fun SeriesChoice(
    adjust: AdjustDraft,
    onChoose: (Int) -> Unit,
) {
    if (adjust.series.size > 1) {
        Text(stringResource(R.string.plan_adjust_which), style = MaterialTheme.typography.titleMedium)
        adjust.series.forEachIndexed { index, series ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Dash.touchTarget)
                    .selectable(selected = index == adjust.chosen, role = Role.RadioButton) { onChoose(index) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = index == adjust.chosen, onClick = null)
                Text(series.title, Modifier.padding(start = Dash.row))
            }
        }
    } else {
        adjust.current?.let { Text(it.title, style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable
private fun AdjustButtons(
    adjust: AdjustDraft,
    onSubmit: () -> Unit,
) {
    val enabled = adjust.changed && adjust.days.isNotEmpty() && !adjust.sending
    if (!adjust.canPreview) {
        ProminentButton(
            onClick = onSubmit,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        ) { Text(stringResource(R.string.plan_adjust_apply)) }
    } else if (adjust.shown == null) {
        ProminentButton(
            onClick = onSubmit,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        ) { Text(stringResource(R.string.plan_preview_button)) }
    } else {
        ProminentButton(
            onClick = onSubmit,
            enabled = !adjust.shown.preview.blocked && !adjust.sending,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        ) { Text(stringResource(R.string.plan_apply)) }
    }
}

/** "Nur diese Woche": a week choice sends `week_start` and never changes the series itself. */
@Composable
private fun WeekOnlyRow(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dash.touchTarget)
            .toggleable(checked, role = Role.Checkbox) { onChange(it) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(Modifier.padding(start = Dash.row)) {
            Text(stringResource(R.string.plan_week_only))
            Text(
                stringResource(R.string.plan_week_only_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The preview's concrete units, creations, and conflicts; nothing is written yet. */
@Composable
private fun AdjustPreview(adjust: AdjustDraft) {
    val shown = adjust.shown
    Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
        Text(stringResource(R.string.plan_preview_title), style = MaterialTheme.typography.titleMedium)
        if (shown == null) {
            Text(
                stringResource(R.string.plan_preview_waiting),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            SeriesPreviewRows(shown.preview)
        }
    }
}

/** The honest effect line for a server without series preview: no simulated calendar. */
@Composable
private fun AdjustEffect(adjust: AdjustDraft) {
    val series = adjust.current ?: return
    val text =
        when {
            !adjust.changed -> stringResource(R.string.plan_adjust_unchanged)
            adjust.days.isEmpty() -> stringResource(R.string.plan_adjust_need_day)
            series is SeriesRef.Program -> stringResource(R.string.plan_adjust_program_effect)
            else -> stringResource(R.string.plan_adjust_routine_effect)
        }
    Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
        Text(stringResource(R.string.plan_preview_title), style = MaterialTheme.typography.titleMedium)
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
