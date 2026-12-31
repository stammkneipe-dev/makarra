package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.input.KeyboardType
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.ui.JournalPanel

/** "Neue Fahrt" (#162): date, minutes 1…600, optional km and kcal, notes. One POST per save. */
@Composable
fun BikeSheet(
    state: SheetState<BikeForm>,
    today: CalendarDate,
    onEdit: ((BikeForm) -> BikeForm) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    val form = state.form
    FormScaffold(R.string.tracking_bike_new, state.status, onSave, onBack) {
        JournalPanel {
            DateField(form.date, today) { day -> onEdit { it.copy(date = day) } }
            NumberField(form.minutes, R.string.tracking_field_minutes, KeyboardType.Number) { text ->
                onEdit { it.copy(minutes = text) }
            }
        }
        NumberField(form.km, R.string.tracking_field_km, KeyboardType.Decimal) { text -> onEdit { it.copy(km = text) } }
        NumberField(form.kcal, R.string.tracking_field_kcal, KeyboardType.Number) { text ->
            onEdit { it.copy(kcal = text) }
        }
        NotesField(form.notes) { text -> onEdit { it.copy(notes = text) } }
    }
}
