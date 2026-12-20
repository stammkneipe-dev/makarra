package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.kraftChipColors
import java.util.Locale

/**
 * "Verschieben" of one unit: a day in its week, then one confirming button that names the target.
 * The series is never part of this sheet; the note says the next unit keeps the original day. The
 * confirm and cancel sit in a footer above the navigation bar, so the gesture bar never covers them.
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
    ModalBottomSheet(
        onDismissRequest = onClose,
        // The sheet carries the actions: open it fully, never half expanded above them.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.navigationBarsPadding()) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Dash.edge),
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
            }
            Column(
                Modifier.padding(horizontal = Dash.edge).padding(top = Dash.gap, bottom = Dash.gap),
                verticalArrangement = Arrangement.spacedBy(Dash.row),
            ) {
                MoveConfirm(move, locale, onConfirm)
                TextButton(
                    onClick = onClose,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                ) { Text(stringResource(R.string.programs_cancel)) }
            }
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
