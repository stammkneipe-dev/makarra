package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate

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
        DateField(form.date, today) { day -> onEdit { it.copy(date = day) } }
        NumberField(form.minutes, R.string.tracking_field_minutes, KeyboardType.Number) { text ->
            onEdit { it.copy(minutes = text) }
        }
        NumberField(form.meters, R.string.tracking_field_meters, KeyboardType.Number) { text ->
            onEdit { it.copy(meters = text) }
        }
        Text(stringResource(R.string.tracking_field_pool), style = MaterialTheme.typography.labelLarge)
        PoolPicker(form.pool) { pool -> onEdit { it.copy(pool = pool) } }
        NumberField(form.kcal, R.string.tracking_field_kcal, KeyboardType.Number) { text ->
            onEdit { it.copy(kcal = text) }
        }
        NotesField(form.notes) { text -> onEdit { it.copy(notes = text) } }
    }
}

@Composable
private fun PoolPicker(
    selected: SwimPool,
    onSelect: (SwimPool) -> Unit,
) {
    val options = SwimPool.entries
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, pool ->
            SegmentedButton(
                selected = pool == selected,
                onClick = { onSelect(pool) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(poolLabel(pool)), maxLines = 1) }
        }
    }
}

internal fun poolLabel(pool: SwimPool): Int =
    when (pool) {
        SwimPool.Short -> R.string.tracking_pool_25
        SwimPool.Long -> R.string.tracking_pool_50
        SwimPool.Open -> R.string.tracking_pool_open
    }
