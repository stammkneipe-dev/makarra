package dev.stammkneipe.makarra.ui.exercises

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.kraftChipColors

@Composable
fun OwnExerciseEditor(
    state: OwnExerciseEditorState,
    onChange: ((OwnExerciseEditorState) -> OwnExerciseEditorState) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    val title = if (state.editingId == null) R.string.catalog_new else R.string.catalog_edit
    CatalogForm(stringResource(title), onBack, state.canSave, onSave) {
        val status = state.status
        if (status is EditorStatus.Failed) CatalogMessage(status.failure.text(), error = true)
        JournalPanel {
            OutlinedTextField(
                value = state.name,
                onValueChange = { name -> onChange { it.copy(name = name.take(OwnExerciseEditorState.NAME_MAX)) } },
                label = { Text(stringResource(R.string.catalog_name)) },
                singleLine = true,
                textStyle =
                    MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        textDirection = TextDirection.Content,
                    ),
                shape = Dash.controlRadius,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.editingId == null) {
                Choices(
                    title = R.string.catalog_kind,
                    options = EditorKind.entries,
                    selected = state.kind,
                    label = { it.label() },
                    onSelect = { kind -> onChange { it.copy(kind = kind) } },
                )
            }
        }
        EditorFields(state, onChange)
    }
}

@Composable
private fun EditorFields(
    state: OwnExerciseEditorState,
    onChange: ((OwnExerciseEditorState) -> OwnExerciseEditorState) -> Unit,
) {
    if (state.kind == EditorKind.Strength) {
        Menu(
            title = R.string.catalog_muscle,
            options = listOf<Muscle?>(null) + Muscle.entries,
            selected = state.muscle,
            label = { it?.label() ?: R.string.catalog_muscle_choose },
            onSelect = { muscle -> onChange { it.copy(muscle = muscle) } },
        )
        Choices(
            title = R.string.catalog_measure,
            options = ExerciseMeasure.entries,
            selected = state.measure,
            label = { it.label() },
            onSelect = { measure -> onChange { it.copy(measure = measure) } },
        )
    }
    Menu(
        title = R.string.catalog_equipment,
        options = listOf<ExerciseEquipment?>(null) + ExerciseEquipment.entries,
        selected = state.equipment,
        label = { it.label() },
        onSelect = { equipment -> onChange { it.copy(equipment = equipment) } },
    )
    OutlinedTextField(
        value = state.notes,
        onValueChange = { notes -> onChange { it.copy(notes = notes.take(NOTES_MAX)) } },
        label = { Text(stringResource(R.string.catalog_notes)) },
        minLines = 3,
        shape = Dash.controlRadius,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** `notes` max length in openapi.json. */
private const val NOTES_MAX = 500

@Composable
private fun <T> Choices(
    @StringRes title: Int,
    options: List<T>,
    selected: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
        ) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(stringResource(label(option)), style = MaterialTheme.typography.bodyLarge) },
                    leadingIcon =
                        if (option == selected) {
                            {
                                Icon(
                                    painterResource(R.drawable.ic_check),
                                    null,
                                    Modifier.size(18.dp),
                                    tint = Color.White,
                                )
                            }
                        } else {
                            null
                        },
                    colors = kraftChipColors(),
                    modifier = Modifier.heightIn(min = Dash.touchTarget),
                )
            }
        }
    }
}

@Composable
private fun <T> Menu(
    @StringRes title: Int,
    options: List<T>,
    selected: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Dash.largeTarget)
                .clickable(role = Role.Button, onClick = { open = true }),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(stringResource(label(selected)), style = MaterialTheme.typography.titleMedium)
            }
            Icon(painterResource(R.drawable.ic_expand), contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(label(option))) },
                    leadingIcon = { RadioButton(selected = option == selected, onClick = null) },
                    onClick = {
                        onSelect(option)
                        open = false
                    },
                )
            }
        }
    }
    HorizontalDivider(color = dashColors().hairline)
}
