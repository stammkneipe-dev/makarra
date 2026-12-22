package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.exercises.BackButton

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
        DateField(form.date, today) { day -> onEdit { it.copy(date = day) } }
        NumberField(form.minutes, R.string.tracking_field_minutes, KeyboardType.Number) { text ->
            onEdit { it.copy(minutes = text) }
        }
        NumberField(form.km, R.string.tracking_field_km, KeyboardType.Decimal) { text -> onEdit { it.copy(km = text) } }
        NumberField(form.kcal, R.string.tracking_field_kcal, KeyboardType.Number) { text ->
            onEdit { it.copy(kcal = text) }
        }
        NotesField(form.notes) { text -> onEdit { it.copy(notes = text) } }
    }
}

/** The frame of a tracking form: title, back, the fields, the status line, and "Sichern". */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
internal fun FormScaffold(
    title: Int,
    status: FormStatus,
    onSave: () -> Unit,
    onBack: () -> Unit,
    fields: @Composable () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(title)) }, navigationIcon = { BackButton(onBack) })
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            fields()
            StatusText(status)
            ProminentButton(
                onClick = onSave,
                enabled = status != FormStatus.Saving,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.tracking_save)) }
        }
    }
}

@Composable
internal fun NumberField(
    value: String,
    label: Int,
    keyboard: KeyboardType,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(NUMBER_MAX)) },
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun NotesField(
    value: String,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(SessionLimits.NOTES_MAX)) },
        label = { Text(stringResource(R.string.tracking_field_notes)) },
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Longer than any valid number of the forms; keeps a pasted text from growing the field. */
private const val NUMBER_MAX = 12
