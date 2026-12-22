package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.GymWeights
import dev.stammkneipe.makarra.model.WeightRange
import dev.stammkneipe.makarra.model.WeightText
import dev.stammkneipe.makarra.model.defaultRanges

private const val MIN_STEP_KG = 0.25

@Composable
internal fun RangeEditor(
    key: WeightKey,
    rows: List<GymWeights>,
    exercises: List<Exercise>,
    onChange: (List<GymWeights>) -> Unit,
    onDismiss: () -> Unit,
) {
    if (key.exerciseId == "") {
        ExercisePickDialog(exercises, onPick = { id ->
            onChange(upsert(rows, GymWeights(key.equipment, id, key.equipment.defaultRanges())))
            onDismiss()
        }, onDismiss = onDismiss)
        return
    }
    val current = rows.firstOrNull { it.equipment == key.equipment && it.exerciseId == key.exerciseId }
    var draft by remember(key) { mutableStateOf(current?.ranges ?: key.equipment.defaultRanges()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(key.equipment.label())) },
        text = { RangeFields(draft) { draft = it } },
        confirmButton = {
            TextButton(onClick = {
                if (draft.all(::validRange)) {
                    onChange(upsert(rows, GymWeights(key.equipment, key.exerciseId, draft)))
                    onDismiss()
                }
            }) { Text(stringResource(R.string.settings_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.training_cancel)) } },
    )
}

@Composable
private fun RangeFields(
    ranges: List<WeightRange>,
    onChange: (List<WeightRange>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ranges.forEachIndexed { index, range ->
            KgField(stringResource(R.string.gym_range_from), range.minKg) { value ->
                onChange(ranges.replace(index, range.copy(minKg = value)))
            }
            KgField(stringResource(R.string.gym_range_to), range.maxKg) { value ->
                onChange(ranges.replace(index, range.copy(maxKg = value)))
            }
            KgField(stringResource(R.string.gym_range_step), range.stepKg) { value ->
                onChange(ranges.replace(index, range.copy(stepKg = value)))
            }
        }
        TextButton(onClick = { onChange(ranges + ranges.lastOrNull().orEmptyRange()) }) {
            Text(stringResource(R.string.gym_add_range))
        }
    }
}

@Composable
internal fun KgField(
    label: String,
    value: Double,
    onValue: (Double) -> Unit,
) {
    // The field keeps what was typed: parsing on every change would rewrite `20.` back to `20.0`,
    // so the zero could never be deleted and the next digit landed behind it.
    var text by rememberSaveable { mutableStateOf(WeightText.exact(value)) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!focused) text = WeightText.exact(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            text = raw
            raw.replace(',', '.').toDoubleOrNull()?.let(onValue)
        },
        label = { Text(label) },
        suffix = { Text(stringResource(R.string.gym_kg)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier =
            Modifier.fillMaxWidth().onFocusChanged { changed ->
                if (focused && !changed.isFocused) text = WeightText.exact(value)
                focused = changed.isFocused
            },
    )
}

private fun List<WeightRange>.replace(
    index: Int,
    range: WeightRange,
): List<WeightRange> = mapIndexed { i, item -> if (i == index) range else item }

private fun WeightRange?.orEmptyRange(): WeightRange = this ?: WeightRange(MIN_STEP_KG, MIN_STEP_KG, MIN_STEP_KG)

internal fun validRange(range: WeightRange): Boolean = range.stepKg >= MIN_STEP_KG && range.maxKg >= range.minKg
