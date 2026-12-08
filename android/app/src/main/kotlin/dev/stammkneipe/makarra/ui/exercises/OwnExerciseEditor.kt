package dev.stammkneipe.makarra.ui.exercises

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.Muscle

/**
 * Create or edit one own exercise. Save is enabled once [OwnExerciseEditorState.write] is valid; a failed save
 * shows its message under the form and keeps every field.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun OwnExerciseEditor(
    state: OwnExerciseEditorState,
    onChange: ((OwnExerciseEditorState) -> OwnExerciseEditorState) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            val title = if (state.editingId == null) R.string.catalog_new else R.string.catalog_edit
            TopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    TextButton(onClick = onSave, enabled = state.canSave) {
                        Text(stringResource(R.string.catalog_save))
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EditorFields(state, onChange)
            val status = state.status
            if (status is EditorStatus.Failed) {
                Text(
                    status.failure.text(),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun EditorFields(
    state: OwnExerciseEditorState,
    onChange: ((OwnExerciseEditorState) -> OwnExerciseEditorState) -> Unit,
) {
    OutlinedTextField(
        value = state.name,
        onValueChange = { name -> onChange { it.copy(name = name.take(OwnExerciseEditorState.NAME_MAX)) } },
        label = { Text(stringResource(R.string.catalog_name)) },
        singleLine = true,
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
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(label(option))) }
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
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(label(selected)))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(stringResource(label(option))) },
                        onClick = {
                            onSelect(option)
                            open = false
                        },
                    )
                }
            }
        }
    }
}
