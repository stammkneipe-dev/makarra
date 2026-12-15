package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.label
import dev.stammkneipe.makarra.ui.planning.FailureText
import kotlinx.coroutines.launch

/**
 * Gym profiles in Einstellungen (#291): the list with the active choice, add, edit, delete. The active
 * gym's equipment reaches the pickers through `LocalGymEquipment`.
 */
@Composable
fun GymsSection(store: GymStore) {
    val gyms by store.gyms.collectAsStateWithLifecycle()
    val failure by store.failure.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<GymEditor?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Header(R.string.settings_gyms)
        DashCard {
            if (gyms.isEmpty()) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(stringResource(R.string.gym_none)) },
                )
            }
            gyms.forEachIndexed { index, gym ->
                if (index > 0) HorizontalDivider(color = dashColors().hairline)
                GymRow(
                    gym = gym,
                    onActivate = { scope.launch { store.activate(gym.id) } },
                    onEdit = { editing = GymEditor(gym) },
                )
            }
            HorizontalDivider(color = dashColors().hairline)
            OutlinedButton(
                onClick = { editing = GymEditor(null) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp),
            ) {
                Text(stringResource(R.string.gym_add))
            }
            failure?.let {
                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FailureText(it)
                    TextButton(onClick = store::dismissFailure, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.planning_ok))
                    }
                }
            }
        }
        Text(
            stringResource(R.string.settings_gyms_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    editing?.let { editor ->
        GymEditorDialog(store, editor.gym) { editing = null }
    }
}

@Composable
private fun GymRow(
    gym: Gym,
    onActivate: () -> Unit,
    onEdit: () -> Unit,
) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { RadioButton(selected = gym.active, onClick = onActivate) },
        headlineContent = { Text(gym.name) },
        supportingContent = {
            Text(
                gym.equipment
                    .map { stringResource(it.label()) }
                    .ifEmpty { listOf(stringResource(R.string.gym_no_equipment)) }
                    .joinToString(" · "),
            )
        },
        trailingContent = {
            TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.gym_edit))
            }
        },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

private data class GymEditor(
    val gym: Gym?,
)

/** One chip per equipment value, selected when the gym has it. */
@OptIn(ExperimentalMaterial3Api::class) // FilterChip is still experimental in Material 3.
@Composable
private fun EquipmentChips(
    chosen: Set<ExerciseEquipment>,
    onToggle: (ExerciseEquipment) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ExerciseEquipment.entries.forEach { equipment ->
            FilterChip(
                selected = equipment in chosen,
                onClick = { onToggle(equipment) },
                label = { Text(stringResource(equipment.label())) },
            )
        }
    }
}

/** The editable fields of one gym: its name and the equipment chips. */
@Composable
private fun GymEditorFields(
    name: String,
    onName: (String) -> Unit,
    chosen: Set<ExerciseEquipment>,
    onToggle: (ExerciseEquipment) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = onName,
            label = { Text(stringResource(R.string.gym_name)) },
            placeholder = { Text(stringResource(R.string.gym_name_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.gym_equipment), style = MaterialTheme.typography.titleSmall)
        EquipmentChips(chosen, onToggle)
    }
}

@Composable
private fun GymEditorDialog(
    store: GymStore,
    gym: Gym?,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember(gym?.id) { mutableStateOf(gym?.name.orEmpty()) }
    var chosen by remember(gym?.id) { mutableStateOf(gym?.equipment?.toSet() ?: emptySet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (gym == null) R.string.gym_new else R.string.gym_edit_title)) },
        text = {
            GymEditorFields(name, { name = it }, chosen) { equipment ->
                chosen = if (equipment in chosen) chosen - equipment else chosen + equipment
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    scope.launch {
                        val ordered = ExerciseEquipment.entries.filter(chosen::contains)
                        if (gym == null) {
                            store.create(name, ordered)
                        } else {
                            store.update(gym.id, name, ordered)
                        }
                        onDismiss()
                    }
                },
            ) {
                Text(stringResource(R.string.settings_save))
            }
        },
        dismissButton = {
            Row {
                if (gym != null) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                store.delete(gym.id)
                                onDismiss()
                            }
                        },
                    ) {
                        Text(stringResource(R.string.gym_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.training_cancel))
                }
            }
        },
    )
}
