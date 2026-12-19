package dev.stammkneipe.makarra.wear

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.Text
import dev.stammkneipe.makarra.model.WatchCommand
import dev.stammkneipe.makarra.model.WatchNextSet
import kotlinx.coroutines.delay

/**
 * Reps and weight of the open set side by side, turned with the rotary input (iOS `SetView.fields`
 * with the Digital Crown). Reps has the focus on a new set; a tap moves it. Edits stay here for
 * [EDIT_DELAY_MILLIS] after the last turn and then go to the phone as one edit, as on iOS.
 * "Erledigt" sends the values shown. In ambient mode one line shows the values and nothing reacts.
 * The small −/+ below step the focused field for watches without rotary input and for TalkBack.
 */
@Composable
internal fun SetEditor(
    next: WatchNextSet,
    ambient: Boolean,
    onEnqueue: (WatchCommand.Action) -> Unit,
) {
    val editor = remember(next.target) { SetEditorState(SetEdit.of(next.reps, next.weightKg)) }

    // The phone changed the shown set (or confirmed the edit): take its values unless own turns wait.
    LaunchedEffect(next.reps, next.weightKg) { editor.phoneValues(SetEdit.of(next.reps, next.weightKg)) }
    LaunchedEffect(editor.edit, editor.dirty) {
        if (editor.dirty) {
            delay(EDIT_DELAY_MILLIS)
            onEnqueue(WatchCommand.Action.Edit(next.target, editor.edit.reps, editor.edit.weightKg))
            editor.dirty = false
        }
    }
    if (ambient) {
        Text(summary(editor.edit), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        return
    }
    FieldRow(editor, next)
    StepButtons(editor.field, editor::step)
    Button(
        onClick = {
            editor.dirty = false
            onEnqueue(WatchCommand.Action.Complete(next.target, editor.edit.reps, editor.edit.weightKg))
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.wear_complete)) }
}

/** The set screen's edit: the values, the focused field, and the rotary remainders. */
private class SetEditorState(
    initial: SetEdit,
) {
    var edit by mutableStateOf(initial)
    var dirty by mutableStateOf(false)
    var field by mutableStateOf(SetField.Reps)
    private val repsSteps = RotarySteps(RotarySteps.REPS_PIXELS_PER_STEP)
    private val weightSteps = RotarySteps(RotarySteps.WEIGHT_PIXELS_PER_STEP)

    fun phoneValues(values: SetEdit) {
        if (!dirty) edit = values
    }

    fun select(chosen: SetField) {
        field = chosen
        repsSteps.reset()
        weightSteps.reset()
    }

    fun rotate(pixels: Float) =
        step(
            when (field) {
                SetField.Reps -> repsSteps.steps(pixels)
                SetField.Weight -> weightSteps.steps(pixels)
            },
        )

    fun step(steps: Int) {
        if (steps == 0) return
        edit = edit.stepped(field, steps)
        dirty = true
    }
}

/** One field's texts: its name, its value, and the TalkBack step actions. */
private data class FieldText(
    val label: String,
    val value: String,
    val more: String,
    val fewer: String,
)

@Composable
private fun FieldRow(
    editor: SetEditorState,
    next: WatchNextSet,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(next.target) { focus.requestFocus() }
    val texts =
        mapOf(
            SetField.Reps to
                FieldText(
                    stringResource(R.string.wear_reps_field),
                    stringResource(R.string.wear_reps_value, editor.edit.reps),
                    stringResource(R.string.wear_more_reps),
                    stringResource(R.string.wear_fewer_reps),
                ),
            SetField.Weight to
                FieldText(
                    stringResource(R.string.wear_weight_field),
                    weightText(editor.edit.weightKg),
                    stringResource(R.string.wear_more_weight),
                    stringResource(R.string.wear_fewer_weight),
                ),
        )
    Row(
        Modifier
            .fillMaxWidth()
            .onRotaryScrollEvent { event ->
                editor.rotate(event.verticalScrollPixels)
                true
            }.focusRequester(focus)
            .focusable(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for ((field, text) in texts) {
            ValueField(
                text = text,
                focused = editor.field == field,
                onSelect = {
                    editor.select(field)
                    // A tap may move focus to the field; the rotary input belongs to the row.
                    focus.requestFocus()
                },
                onStep = { steps ->
                    editor.select(field)
                    editor.step(steps)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StepButtons(
    field: SetField,
    step: (Int) -> Unit,
) {
    val fewer = stringResource(if (field == SetField.Reps) R.string.wear_fewer_reps else R.string.wear_fewer_weight)
    val more = stringResource(if (field == SetField.Reps) R.string.wear_more_reps else R.string.wear_more_weight)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        OutlinedButton(
            onClick = { step(-1) },
            modifier = Modifier.weight(1f).semantics { contentDescription = fewer },
        ) { Text("−", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }
        OutlinedButton(
            onClick = { step(1) },
            modifier = Modifier.weight(1f).semantics { contentDescription = more },
        ) { Text("+", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }
    }
}

/** One value the rotary input turns; the focused one has the thick primary outline (#315 on iOS). */
@Composable
private fun ValueField(
    text: FieldText,
    focused: Boolean,
    onSelect: () -> Unit,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val hint = stringResource(R.string.wear_rotary_hint)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) colors.primary else colors.outlineVariant,
                shape = RoundedCornerShape(8.dp),
            ).clickable(onClick = onSelect)
            .semantics {
                contentDescription = "${text.label}, $hint"
                stateDescription = text.value
                selected = focused
                customActions =
                    listOf(
                        CustomAccessibilityAction(text.more) {
                            onStep(1)
                            true
                        },
                        CustomAccessibilityAction(text.fewer) {
                            onStep(-1)
                            true
                        },
                    )
            }.padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text.value, style = MaterialTheme.typography.titleMedium, maxLines = 1, textAlign = TextAlign.Center)
    }
}

@Composable
private fun weightText(weightKg: Double?): String =
    weightKg?.let { stringResource(R.string.wear_weight_value, weightNumber(it)) }
        ?: stringResource(R.string.wear_bodyweight)

@Composable
private fun summary(edit: SetEdit): String {
    val reps = stringResource(R.string.wear_reps_value, edit.reps)
    return "$reps × ${weightText(edit.weightKg)}"
}

/** iOS `WatchWorkoutModel.editDelay`: the edit goes out once the rotary input rests. */
private const val EDIT_DELAY_MILLIS = 600L
