package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetEntryInput
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.Stepper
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
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val reps = stringResource(R.string.history_reps_value, set.reps)
        Stepper(
            reps,
            stringResource(R.string.history_less, stringResource(R.string.history_reps_of, label)) to
                stringResource(R.string.history_more_of, stringResource(R.string.history_reps_of, label)),
            canDecrease = !saving && set.reps > 1,
            canIncrease = !saving && set.reps < SetEntryInput.MAX_REPS,
        ) { actions.stepReps(set.id, it) }
        WeightField(set, label) { actions.setWeight(set.id, it) }
        EffortToggle(set, label) { effort = !effort }
    }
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
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val seconds = set.durationS ?: 0
        Stepper(
            stringResource(R.string.history_seconds, seconds),
            stringResource(R.string.history_less, stringResource(R.string.history_time_of, label)) to
                stringResource(R.string.history_more_of, stringResource(R.string.history_time_of, label)),
            canDecrease = !saving,
            canIncrease = !saving,
        ) { actions.stepHold(set.id, it) }
        WeightField(set, label) { actions.setWeight(set.id, it) }
    }
}

/** A cardio interval: duration in half minutes and level, each saved on every tap. */
@Composable
internal fun CardioRow(
    set: SetEntry,
    label: String,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
    ) {
        Stepper(
            clock(set.durationS ?: 0),
            stringResource(R.string.history_less, stringResource(R.string.history_duration_of, label)) to
                stringResource(R.string.history_more_of, stringResource(R.string.history_duration_of, label)),
            canDecrease = !saving,
            canIncrease = !saving,
        ) { actions.stepCardioDuration(set.id, it) }
        val level = set.level
        Stepper(
            level?.let { stringResource(R.string.training_cardio_level, it) }
                ?: stringResource(R.string.history_level_none),
            stringResource(R.string.history_less, stringResource(R.string.history_level_of, label)) to
                stringResource(R.string.history_more_of, stringResource(R.string.history_level_of, label)),
            canDecrease = !saving && level != null,
            canIncrease = !saving,
        ) { actions.stepCardioLevel(set.id, it) }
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
        suffix = { Text("kg") },
        singleLine = true,
        isError = parsed == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        modifier =
            Modifier
                .width(WEIGHT_WIDTH)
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
    onClick: () -> Unit,
) {
    val rated = set.setType != SetType.Normal || set.rpe != null || set.rir != null
    IconButton(onClick = onClick) {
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
    // Two equal columns keep the row still when RPE takes a half step, as in the live set row.
    Row(
        Modifier.fillMaxWidth().padding(top = Dash.unit),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Stepper(
                effortValue(R.string.training_rpe_value, set.rpe?.let(::rpeText)),
                "${stringResource(R.string.training_rpe_minus)}, $label" to
                    "${stringResource(R.string.training_rpe_plus)}, $label",
                canDecrease = !saving && set.rpe != null,
                canIncrease = !saving,
            ) { actions.stepRpe(set.id, it) }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Stepper(
                effortValue(R.string.training_rir_value, set.rir?.toString()),
                "${stringResource(R.string.training_rir_minus)}, $label" to
                    "${stringResource(R.string.training_rir_plus)}, $label",
                canDecrease = !saving && set.rir != null,
                canIncrease = !saving,
            ) { actions.stepRir(set.id, it) }
        }
    }
}

private val WEIGHT_WIDTH = 112.dp
