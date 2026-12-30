package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.EquipmentId
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.GymWeights
import dev.stammkneipe.makarra.model.WeightRange
import dev.stammkneipe.makarra.model.defaultRanges
import dev.stammkneipe.makarra.model.takesRanges
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashMuted
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.currentLocale

@Composable
fun StudioWeightsScreen(
    gym: Gym,
    exercises: List<Exercise>,
    onSave: suspend (List<GymWeights>) -> Call<*>,
    onEquipment: () -> Unit,
    onBack: () -> Unit,
) {
    val saved = gym.weights
    var rows by remember(gym.id, saved) { mutableStateOf(saved) }
    var editing by remember { mutableStateOf<WeightEdit?>(null) }
    val shown = gym.equipmentDetail.filter { it.takesRanges() }
    StudioScaffold(
        stringResource(R.string.gym_weights),
        onBack,
        onSave = if (shown.isEmpty()) null else suspend { onSave(rows) },
        saveEnabled = rows != saved,
    ) { modifier ->
        LazyColumn(
            modifier.fillMaxSize(),
            contentPadding = PaddingValues(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            if (shown.isEmpty()) {
                item {
                    DashCard {
                        Text(stringResource(R.string.gym_weights_empty))
                        ProminentButton(onEquipment, Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget)) {
                            Text(stringResource(R.string.gym_equipment_title))
                        }
                    }
                }
            } else {
                item { DashMuted(stringResource(R.string.gym_weights_hint)) }
            }
            items(shown, key = { it.name }) { id ->
                WeightCard(id, rows, exercises, onEdit = { editing = it }) { rows = upsert(rows, it) }
            }
            item { DashMuted(stringResource(R.string.gym_plates_hint)) }
        }
    }
    when (val edit = editing) {
        is WeightEdit.Pick ->
            ExercisePickDialog(exercises, onPick = { id ->
                editing = WeightEdit.Ranges(rows.forExercise(edit.equipment, id))
            }, onDismiss = { editing = null })
        is WeightEdit.Ranges ->
            RangeEditor(
                edit.entry,
                exercises,
                onApply = { rows = upsert(rows, it) },
                onRemove = if (edit.entry in rows) ({ rows = rows - edit.entry }) else null,
                onDismiss = { editing = null },
            )
        null -> Unit
    }
}

private sealed interface WeightEdit {
    data class Pick(
        val equipment: EquipmentId,
    ) : WeightEdit

    data class Ranges(
        val entry: GymWeights,
    ) : WeightEdit
}

@Composable
private fun WeightCard(
    id: EquipmentId,
    rows: List<GymWeights>,
    exercises: List<Exercise>,
    onEdit: (WeightEdit) -> Unit,
    onAccept: (GymWeights) -> Unit,
) {
    val base = rows.firstOrNull { it.equipment == id && it.exerciseId == null }
    val entry = base ?: GymWeights(id, null, id.defaultRanges())
    val caption = rangeCaption(entry.ranges)
    DashCard {
        StudioLink(
            stringResource(id.label()),
            if (base == null) stringResource(R.string.gym_suggestion, caption) else caption,
        ) { onEdit(WeightEdit.Ranges(entry)) }
        rows.filter { it.equipment == id && it.exerciseId != null }.forEach { row ->
            HorizontalDivider(color = dashColors().hairline)
            StudioLink(row.exerciseName(exercises), rangeCaption(row.ranges)) { onEdit(WeightEdit.Ranges(row)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            if (base == null) {
                TextButton(onClick = { onAccept(entry) }) { Text(stringResource(R.string.gym_accept)) }
            }
            TextButton(onClick = { onEdit(WeightEdit.Pick(id)) }) { Text(stringResource(R.string.gym_add_exercise)) }
        }
    }
}

@Composable
private fun rangeCaption(ranges: List<WeightRange>): String {
    val resources = LocalResources.current
    val locale = currentLocale()
    return ranges.joinToString("\n") {
        resources.getString(
            R.string.gym_range_caption,
            it.minKg.kgText(locale),
            it.maxKg.kgText(locale),
            it.stepKg.kgText(locale),
        )
    }
}

internal fun GymWeights.exerciseName(exercises: List<Exercise>): String =
    exercises.firstOrNull { it.id == exerciseId }?.displayName ?: exerciseId.orEmpty()

internal fun List<GymWeights>.forExercise(
    equipment: EquipmentId,
    exerciseId: String,
): GymWeights {
    val matching = filter { it.equipment == equipment }
    val base = matching.firstOrNull { it.exerciseId == null }?.ranges ?: equipment.defaultRanges()
    return matching.firstOrNull { it.exerciseId == exerciseId } ?: GymWeights(equipment, exerciseId, base)
}

internal fun upsert(
    rows: List<GymWeights>,
    entry: GymWeights,
): List<GymWeights> {
    val index = rows.indexOfFirst { it.equipment == entry.equipment && it.exerciseId == entry.exerciseId }
    return if (index < 0) rows + entry else rows.toMutableList().apply { set(index, entry) }
}
