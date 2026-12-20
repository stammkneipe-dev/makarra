package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Weekday
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * The scrolling part of a sheet. Capped, so a long preview scrolls and the footer stays on screen;
 * a short form still wraps to its own height.
 */
@Composable
private fun sheetContentMaxHeight() = (LocalConfiguration.current.screenHeightDp * SHEET_CONTENT_FRACTION).dp

private const val SHEET_CONTENT_FRACTION = 0.55f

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
 * The sheet's taps; [submit] is the one button: preview, apply the shown preview, or the direct save.
 */
class PlanAdjustActions(
    val choose: (Int) -> Unit = {},
    val toggleDay: (Weekday) -> Unit = {},
    val scope: (SeriesScope) -> Unit = {},
    val skip: (String) -> Unit = {},
    val submit: () -> Unit = {},
    val close: () -> Unit = {},
)

/**
 * "Anpassen" of a series: which program or routine, its training days, an explicit "nur diese Woche
 * (dates)" or "dauerhaft", then a preview with the concrete affected units and conflicts before
 * anything is written. Without the server's week scope only the permanent change is offered.
 */
@OptIn(ExperimentalMaterial3Api::class) // ModalBottomSheet is still experimental in Material 3.
@Composable
fun PlanAdjustSheet(
    adjust: AdjustDraft,
    failure: ApiFailure?,
    actions: PlanAdjustActions,
) {
    val locale = currentLocale()
    ModalBottomSheet(
        onDismissRequest = actions.close,
        // The sheet carries the actions: open it fully, never half expanded above them.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        // Bounded to most of the screen: the footer (apply and cancel) always fits above the
        // navigation bar, and a long preview scrolls in the middle instead of pushing it out.
        Column(Modifier.navigationBarsPadding()) {
            Column(
                Modifier
                    .heightIn(max = sheetContentMaxHeight())
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Dash.edge),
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
                    ScopeRows(adjust, locale, actions.scope)
                    SkipRows(adjust, locale, actions.skip)
                    AdjustPreview(adjust)
                } else {
                    AdjustEffect(adjust)
                }
            }
            Column(
                Modifier.padding(horizontal = Dash.edge).padding(top = Dash.gap, bottom = Dash.gap),
                verticalArrangement = Arrangement.spacedBy(Dash.row),
            ) {
                AdjustButtons(adjust, actions.submit)
                TextButton(
                    onClick = actions.close,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                ) { Text(stringResource(R.string.programs_cancel)) }
            }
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
