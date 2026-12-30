package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetEntryInput
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.Stepper
import dev.stammkneipe.makarra.ui.effortLabel
import dev.stammkneipe.makarra.ui.effortValue
import dev.stammkneipe.makarra.ui.kraftChipColors
import dev.stammkneipe.makarra.ui.rpeText
import dev.stammkneipe.makarra.ui.setTypeLabel
import dev.stammkneipe.makarra.ui.training.clock

// The set rows of the history editor: reps, holds, cardio intervals, weight, and the effort line.

/** Reps save on each tap; the weight on focus loss or Done, so typing "62,5" is one request. */
@Composable
internal fun RepRow(
    set: SetEntry,
    label: String,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    var effort by rememberSaveable(set.id) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            SetHeading(label)
            effortLabel(set)?.let { Muted(it) }
        }
        EffortToggle(set, label, effort) { effort = !effort }
    }
    SetInputs(
        first = {
            Stepper(
                stringResource(R.string.history_reps_value, set.reps),
                stringResource(R.string.history_less, stringResource(R.string.history_reps_of, label)) to
                    stringResource(R.string.history_more_of, stringResource(R.string.history_reps_of, label)),
                canDecrease = !saving && set.reps > 1,
                canIncrease = !saving && set.reps < SetEntryInput.MAX_REPS,
            ) { actions.stepReps(set.id, it) }
        },
        second = { WeightField(set, label) { actions.setWeight(set.id, it) } },
    )
    if (effort) EffortRow(set, label, saving, actions)
}

/** A time set (ADR-016): seconds in 5 s steps, saved on each tap, and the weight. */
@Composable
internal fun HoldRow(
    set: SetEntry,
    label: String,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    SetHeading(label)
    SetInputs(
        first = {
            Stepper(
                stringResource(R.string.history_seconds, set.durationS ?: 0),
                stringResource(R.string.history_less, stringResource(R.string.history_time_of, label)) to
                    stringResource(R.string.history_more_of, stringResource(R.string.history_time_of, label)),
                canDecrease = !saving,
                canIncrease = !saving,
            ) { actions.stepHold(set.id, it) }
        },
        second = { WeightField(set, label) { actions.setWeight(set.id, it) } },
    )
}

/** A cardio interval: duration in half minutes and level, each saved on every tap. */
@Composable
internal fun CardioRow(
    set: SetEntry,
    label: String,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    SetHeading(label)
    SetInputs(
        first = {
            Stepper(
                clock(set.durationS ?: 0),
                stringResource(R.string.history_less, stringResource(R.string.history_duration_of, label)) to
                    stringResource(R.string.history_more_of, stringResource(R.string.history_duration_of, label)),
                canDecrease = !saving,
                canIncrease = !saving,
            ) { actions.stepCardioDuration(set.id, it) }
        },
        second = {
            val level = set.level
            Stepper(
                level?.let { stringResource(R.string.training_cardio_level, it) }
                    ?: stringResource(R.string.history_level_none),
                stringResource(R.string.history_less, stringResource(R.string.history_level_of, label)) to
                    stringResource(R.string.history_more_of, stringResource(R.string.history_level_of, label)),
                canDecrease = !saving && level != null,
                canIncrease = !saving,
            ) { actions.stepCardioLevel(set.id, it) }
        },
    )
}

@Composable
private fun SetHeading(label: String) {
    Text(
        label,
        Modifier.padding(vertical = Dash.row),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SetInputs(
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < MIN_PAIR_WIDTH || LocalDensity.current.fontScale >= STACK_INPUTS) {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
                Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { first() }
                Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { second() }
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Dash.gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), propagateMinConstraints = true) { first() }
                Box(Modifier.weight(1f), propagateMinConstraints = true) { second() }
            }
        }
    }
}

/** The weight as typed: empty is bodyweight (0 kg), an unreadable value snaps back to the stored one. */
@Composable
private fun WeightField(
    set: SetEntry,
    label: String,
    onCommit: (Double) -> Unit,
) {
    var text by remember(set.id) { mutableStateOf(weightText(set.weightKg)) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    LaunchedEffect(set.weightKg) { if (!focused) text = weightText(set.weightKg) }
    val parsed = weightInput(text)
    val spoken = stringResource(R.string.history_weight_label, label)
    OutlinedTextField(
        value = text,
        onValueChange = { text = SetEntryInput.weightText(it) },
        suffix = { Text(stringResource(R.string.gym_kg), Modifier.padding(start = Dash.unit)) },
        textStyle = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum", textAlign = TextAlign.End),
        shape = Dash.controlRadius,
        singleLine = true,
        isError = parsed == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics { contentDescription = spoken }
                .onFocusChanged { state ->
                    if (focused && !state.isFocused) {
                        val weight = weightInput(text)
                        if (weight == null) text = weightText(set.weightKg) else onCommit(weight)
                    }
                    focused = state.isFocused
                },
    )
}

@Composable
private fun EffortToggle(
    set: SetEntry,
    label: String,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val rated = set.setType != SetType.Normal || set.rpe != null || set.rir != null
    IconButton(onClick = onClick, modifier = Modifier.semantics { selected = expanded }) {
        Icon(
            painterResource(R.drawable.ic_more),
            contentDescription = stringResource(R.string.history_set_settings, label),
            tint = if (rated) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Set type chips and RPE/RIR steppers (issue #288), like the live set row's second line. */
@Composable
private fun EffortRow(
    set: SetEntry,
    label: String,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    FlowRow(
        Modifier.padding(top = Dash.unit),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
    ) {
        if (!set.warmup) {
            SetType.entries.forEach { type ->
                FilterChip(
                    selected = set.setType == type,
                    colors = kraftChipColors(),
                    onClick = { actions.setType(set.id, type) },
                    enabled = !saving,
                    label = { Text(setTypeLabel(type)) },
                )
            }
        }
    }
    SetInputs(
        first = {
            Stepper(
                effortValue(R.string.training_rpe_value, set.rpe?.let(::rpeText)),
                "${stringResource(R.string.training_rpe_minus)}, $label" to
                    "${stringResource(R.string.training_rpe_plus)}, $label",
                canDecrease = !saving && set.rpe != null,
                canIncrease = !saving,
            ) { actions.stepRpe(set.id, it) }
        },
        second = {
            Stepper(
                effortValue(R.string.training_rir_value, set.rir?.toString()),
                "${stringResource(R.string.training_rir_minus)}, $label" to
                    "${stringResource(R.string.training_rir_plus)}, $label",
                canDecrease = !saving && set.rir != null,
                canIncrease = !saving,
            ) { actions.stepRir(set.id, it) }
        },
    )
}

private val MIN_PAIR_WIDTH = 340.dp
private const val STACK_INPUTS = 1.4f
