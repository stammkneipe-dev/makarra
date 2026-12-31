package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel

/** A swim (#162, ADR-017): date, minutes, optional meters, pool 25 m, 50 m or open water, kcal, notes. */
@Composable
fun SwimSheet(
    state: SheetState<SwimForm>,
    today: CalendarDate,
    onEdit: ((SwimForm) -> SwimForm) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    val form = state.form
    FormScaffold(R.string.tracking_swim_new, state.status, onSave, onBack) {
        JournalPanel {
            DateField(form.date, today) { day -> onEdit { it.copy(date = day) } }
            NumberField(form.minutes, R.string.tracking_field_minutes, KeyboardType.Number) { text ->
                onEdit { it.copy(minutes = text) }
            }
        }
        NumberField(form.meters, R.string.tracking_field_meters, KeyboardType.Number) { text ->
            onEdit { it.copy(meters = text) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
            Text(stringResource(R.string.tracking_field_pool), style = MaterialTheme.typography.titleMedium)
            TrackingChoices(SwimPool.entries, form.pool, ::poolLabel) { pool -> onEdit { it.copy(pool = pool) } }
        }
        NumberField(form.kcal, R.string.tracking_field_kcal, KeyboardType.Number) { text ->
            onEdit { it.copy(kcal = text) }
        }
        NotesField(form.notes) { text -> onEdit { it.copy(notes = text) } }
    }
}

internal fun poolLabel(pool: SwimPool): Int =
    when (pool) {
        SwimPool.Short -> R.string.tracking_pool_25
        SwimPool.Long -> R.string.tracking_pool_50
        SwimPool.Open -> R.string.tracking_pool_open
    }
