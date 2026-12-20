package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.EquipmentId
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.GymWeights
import dev.stammkneipe.makarra.model.defaultRanges
import dev.stammkneipe.makarra.model.takesRanges

/** Ranges for the checked ids that take them. Barbells stay on the plates screen. */
@Composable
fun StudioWeightsScreen(
    detail: List<EquipmentId>,
    saved: List<GymWeights>,
    exercises: List<Exercise>,
    onSave: (List<GymWeights>) -> Unit,
    onBack: () -> Unit,
) {
    var rows by remember(saved) { mutableStateOf(saved) }
    var editing by remember { mutableStateOf<WeightKey?>(null) }
    val shown = detail.filter { it.takesRanges() }
    StudioScaffold(stringResource(R.string.gym_weights), onBack, { onSave(rows) }) { modifier ->
        Column(modifier.fillMaxSize()) {
            Text(
                stringResource(R.string.gym_plates_hint),
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall,
            )
            LazyColumn(Modifier.weight(1f)) {
                items(shown, key = { it.name }) { id ->
                    WeightRow(id, rows, exercises) { editing = it }
                }
            }
        }
    }
    editing?.let { key ->
        RangeEditor(key, rows, exercises, onChange = { rows = it }) { editing = null }
    }
}

internal data class WeightKey(
    val equipment: EquipmentId,
    val exerciseId: String?,
)

@Composable
private fun WeightRow(
    id: EquipmentId,
    rows: List<GymWeights>,
    exercises: List<Exercise>,
    onEdit: (WeightKey) -> Unit,
) {
    val own = rows.filter { it.equipment == id && it.exerciseId != null }
    ListItem(
        headlineContent = { Text(stringResource(id.label())) },
        supportingContent = { Text(rangeCaption(rows, id, null)) },
        trailingContent = {
            TextButton(onClick = { onEdit(WeightKey(id, null)) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.gym_edit))
            }
        },
    )
    own.forEach { row ->
        val name = exercises.firstOrNull { it.id == row.exerciseId }?.displayName ?: row.exerciseId.orEmpty()
        ListItem(
            headlineContent = { Text(name) },
            supportingContent = { Text(stringResource(R.string.gym_per_exercise)) },
            trailingContent = {
                TextButton(
                    onClick = { onEdit(WeightKey(id, row.exerciseId)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.gym_edit))
                }
            },
        )
    }
    TextButton(onClick = { onEdit(WeightKey(id, "")) }, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.gym_add_exercise))
    }
}

@Composable
private fun rangeCaption(
    rows: List<GymWeights>,
    id: EquipmentId,
    exerciseId: String?,
): String {
    val ranges = rows.firstOrNull { it.equipment == id && it.exerciseId == exerciseId }?.ranges ?: id.defaultRanges()
    return ranges.joinToString(" · ") { "${it.minKg}–${it.maxKg} / ${it.stepKg}" }
}

internal fun upsert(
    rows: List<GymWeights>,
    entry: GymWeights,
): List<GymWeights> = rows.filterNot { it.equipment == entry.equipment && it.exerciseId == entry.exerciseId } + entry
