package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.GymWeights
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.currentLocale

private const val STACK_FIELDS_AT = 1.3f

@Composable
internal fun RangeEditor(
    entry: GymWeights,
    exercises: List<Exercise>,
    onApply: (GymWeights) -> Unit,
    onRemove: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val locale = currentLocale()
    var draft by remember(entry, locale) { mutableStateOf(entry.ranges.map { RangeDraft(it, locale) }) }
    val parsed = draft.mapNotNull { it.parsed() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(entry.equipment.label())) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dash.row),
            ) {
                if (entry.exerciseId != null) Text(entry.exerciseName(exercises))
                draft.forEachIndexed { index, range ->
                    if (index > 0) HorizontalDivider(color = dashColors().hairline)
                    RangeFields(
                        range,
                        index,
                        removable = draft.size > 1,
                        onRemove = { draft = draft.toMutableList().apply { removeAt(index) } },
                    ) { next -> draft = draft.toMutableList().apply { set(index, next) } }
                }
                TextButton(
                    enabled = draft.size < MAX_RANGES,
                    onClick = { draft = draft + RangeDraft("", "", "") },
                ) { Text(stringResource(R.string.gym_add_range)) }
                if (onRemove != null) {
                    TextButton(onClick = {
                        onRemove()
                        onDismiss()
                    }) {
                        Text(stringResource(R.string.gym_remove_weights), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed.size == draft.size && parsed.isNotEmpty(),
                onClick = {
                    onApply(entry.copy(ranges = parsed))
                    onDismiss()
                },
            ) { Text(stringResource(R.string.plan_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.training_cancel)) } },
    )
}

@Composable
private fun RangeFields(
    range: RangeDraft,
    index: Int,
    removable: Boolean,
    onRemove: () -> Unit,
    onChange: (RangeDraft) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.gym_range_number, index + 1),
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
        )
        if (removable) {
            IconButton(onClick = onRemove) {
                Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.gym_remove_range, index + 1))
            }
        }
    }
    val bounds: @Composable (Modifier) -> Unit = { modifier ->
        KgField(stringResource(R.string.gym_range_from), range.from, modifier) { onChange(range.copy(from = it)) }
        KgField(stringResource(R.string.gym_range_to), range.to, modifier) { onChange(range.copy(to = it)) }
    }
    if (LocalDensity.current.fontScale >= STACK_FIELDS_AT) {
        bounds(Modifier.fillMaxWidth())
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) { bounds(Modifier.weight(1f)) }
    }
    KgField(stringResource(R.string.gym_range_step), range.step) { onChange(range.copy(step = it)) }
    if (range.parsed() == null) {
        Text(
            stringResource(R.string.gym_invalid_range),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
internal fun KgField(
    label: String,
    value: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onValue: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label) },
        suffix = { Text(stringResource(R.string.gym_kg)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = modifier,
    )
}
