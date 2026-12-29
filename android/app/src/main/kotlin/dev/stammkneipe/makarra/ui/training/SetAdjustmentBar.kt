package dev.stammkneipe.makarra.ui.training

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DefaultWatchFlow
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.SetEntryInput
import dev.stammkneipe.makarra.model.SetPath
import dev.stammkneipe.makarra.model.WeightText
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.EditableStepper
import dev.stammkneipe.makarra.ui.ProminentButton

internal enum class SetValue { Reps, Weight }

internal data class SetSelection(
    val exercise: LocalId,
    val set: LocalId,
    val field: SetValue,
)

/** Bounds in window pixels of one set row, reported while it is the edited row. */
internal data class EditedRow(
    val set: LocalId,
    val bounds: Rect,
)

/** One selection for the entire list, by stable IDs so reordering never redirects an edit. */
internal class SetEditor {
    var current by mutableStateOf<SetSelection?>(null)
        private set

    /**
     * Bumped on every tap, even of the same chip: the field takes its text again and reopens a
     * closed keyboard, which an unchanged selection alone would not do.
     */
    var revision by mutableIntStateOf(0)
        private set

    /** The editing bar's height in pixels; the screen keeps the edited row above it. */
    var barHeight by mutableIntStateOf(0)

    var editedRow by mutableStateOf<EditedRow?>(null)
        private set

    fun reveal(
        set: LocalId,
        bounds: Rect,
    ) {
        editedRow = EditedRow(set, bounds)
    }

    fun select(next: SetSelection) {
        current = next
        revision += 1
    }

    fun close() {
        current = null
    }
}

@Composable
internal fun SetAdjustmentBar(
    editor: SetEditor,
    draft: WorkoutDraft,
    actions: LiveActions,
    normalBar: @Composable () -> Unit,
) {
    val selected = editor.current
    val exercise = draft.exercises.find { it.id == selected?.exercise }
    val set = exercise?.sets?.find { it.id == selected?.set && !it.done }
    if (selected == null || exercise == null || set == null) {
        if (selected != null) LaunchedEffect(selected) { editor.close() }
        normalBar()
        return
    }
    BackHandler(onBack = editor::close)
    val path = SetPath(draft.exercises.indexOf(exercise), exercise.sets.indexOf(set))
    val label = DefaultWatchFlow.label(path, draft.exercises) ?: setLabel(exercise, set)
    val caption = "${exercise.name} · $label"
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = Dash.row) {
        Column(
            Modifier
                .fillMaxWidth()
                // Edge to edge: clear the navigation bar and the keyboard once, whichever is taller.
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = EDGE, vertical = GAP),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    caption,
                    Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                )
                (draft.rest as? RestState.Running)?.let { RestTile(it, actions::skipRest, Modifier.weight(1f)) }
                IconButton(onClick = editor::close) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.training_rest_done))
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = Dash.unit),
                horizontalArrangement = Arrangement.spacedBy(Dash.gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AdjustValue(selected, set, editor.revision, actions, Modifier.weight(1f))
                ProminentButton(
                    onClick = { actions.toggle(exercise.id, set.id) },
                    modifier = Modifier.heightIn(min = Dash.touchTarget),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        stringResource(R.string.training_complete_label, caption),
                    )
                }
            }
        }
    }
}

@Composable
private fun AdjustValue(
    selected: SetSelection,
    set: DraftSet,
    revision: Int,
    actions: LiveActions,
    modifier: Modifier,
) {
    val focus = LocalFocusManager.current
    val labels =
        when (selected.field) {
            SetValue.Reps ->
                stringResource(R.string.training_reps_minus) to stringResource(R.string.training_reps_plus)
            SetValue.Weight ->
                stringResource(R.string.training_weight_minus) to stringResource(R.string.training_weight_plus)
        }
    Box(modifier) {
        EditableStepper(
            labels = labels,
            onStep = { step ->
                // The field's text leads while it is focused; a step changes the draft underneath it.
                focus.clearFocus()
                when (selected.field) {
                    SetValue.Reps -> actions.edit(selected.exercise, set.id, set.reps + step, set.weightKg)
                    SetValue.Weight -> {
                        val kg = if (step > 0) heavier(set.weightKg) else lighter(set.weightKg)
                        actions.edit(selected.exercise, set.id, set.reps, kg)
                    }
                }
            },
        ) {
            SetValueField(set, selected, revision, actions)
        }
    }
}

/**
 * Direct entry for the selected set value: the text is the field's own state, so `62,` is never
 * rewritten mid-entry, and every readable keystroke reaches the draft at once. An empty weight is
 * bodyweight. Done only closes the keyboard; the check button still completes the set.
 */
@Composable
private fun SetValueField(
    set: DraftSet,
    selected: SetSelection,
    revision: Int,
    actions: LiveActions,
) {
    val field = selected.field
    val focus = LocalFocusManager.current
    val stored = storedText(field, set)
    // One field per selection: a switch starts from that set's value, all of it selected, and the
    // typed text belongs to this selection alone.
    key(set.id, field) {
        var value by rememberSaveable(stateSaver = TextFieldValue.Saver) {
            mutableStateOf(TextFieldValue(stored, TextRange(0, stored.length)))
        }
        var focused by remember { mutableStateOf(false) }
        val requester = remember { FocusRequester() }
        // A new selection, or the same chip again after Done, selects the value and opens the keyboard.
        // While the field is focused the text is left alone, so a tap never eats a correction.
        LaunchedEffect(revision) {
            if (!focused) {
                // A keystroke that arrived before this effect ran is a correction, not a value to replace.
                if (value.text == stored) value = value.copy(selection = TextRange(0, stored.length))
                requester.requestFocus()
            }
        }
        // A step, bodyweight or another edit changes the draft from outside; typed text is never rewritten.
        LaunchedEffect(stored) {
            if (!focused && value.text != stored) value = TextFieldValue(stored, TextRange(stored.length))
        }
        val label =
            stringResource(if (field == SetValue.Reps) R.string.catalog_measure_reps else R.string.weight_field_kg)
        val invalid = value.text.isNotEmpty() && !readable(field, value.text)
        BasicTextField(
            value = value,
            onValueChange = { changed ->
                value = filtered(field, value, changed)
                applyValue(field, value.text, set, selected, actions)
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusRequester(requester)
                    .onFocusChanged { state ->
                        focused = state.isFocused
                        // Leaving the field drops half-typed or unreadable text; it never reached the draft.
                        if (!state.isFocused) value = TextFieldValue(stored, TextRange(stored.length))
                    }.semantics { contentDescription = label },
            textStyle =
                MaterialTheme.typography.titleMedium.copy(
                    fontFeatureSettings = "tnum",
                    textAlign = TextAlign.Center,
                    color = if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = if (field == SetValue.Reps) KeyboardType.Number else KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            visualTransformation =
                SetUnitText(
                    unit = if (field == SetValue.Reps) "×" else " " + stringResource(R.string.gym_kg),
                    placeholder = if (field == SetValue.Weight) stringResource(R.string.training_bodyweight) else "",
                    muted = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
        )
    }
}

/** What the field shows when it opens: the draft's value, empty for bodyweight. */
private fun storedText(
    field: SetValue,
    set: DraftSet,
): String =
    when (field) {
        SetValue.Reps -> set.reps.toString()
        SetValue.Weight -> set.weightKg?.let(WeightText::exact).orEmpty()
    }

/**
 * The keyboard change kept to what the parser reads, with cursor and composing region clamped to it.
 * A single keystroke past the field's shape is ignored whole, so the text and cursor stay put.
 */
internal fun filtered(
    field: SetValue,
    previous: TextFieldValue,
    changed: TextFieldValue,
): TextFieldValue {
    val next =
        when (field) {
            SetValue.Reps -> SetEntryInput.repsText(changed.text)
            SetValue.Weight -> SetEntryInput.weightText(changed.text)
        }
    if (next.length < changed.text.length && changed.text.length == previous.text.length + 1) return previous

    fun Int.clamped() = coerceAtMost(next.length)

    val selection = changed.selection
    // The IME keeps its own copy of the composing text. Dropping it desyncs Gboard: the next
    // backspace re-commits stale digits instead of deleting, or brings back a deleted zero.
    val composition =
        changed.composition
            ?.let { TextRange(it.start.clamped(), it.end.clamped()) }
            ?.takeIf { !it.collapsed }
    return TextFieldValue(
        next,
        TextRange(selection.start.clamped(), selection.end.clamped()),
        composition,
    )
}

/** Every readable keystroke reaches the draft; unreadable or out-of-range text is kept, never saved. */
private fun applyValue(
    field: SetValue,
    text: String,
    set: DraftSet,
    selected: SetSelection,
    actions: LiveActions,
) {
    when (field) {
        SetValue.Reps ->
            SetEntryInput.reps(text)?.let { actions.edit(selected.exercise, set.id, it, set.weightKg) }
        SetValue.Weight ->
            if (text.isBlank()) {
                actions.edit(selected.exercise, set.id, set.reps, null)
            } else {
                SetEntryInput.weightKg(text)?.let { actions.edit(selected.exercise, set.id, set.reps, it) }
            }
    }
}

/** One parser for the field and its colour: reps are whole, weight takes both separators. */
private fun readable(
    field: SetValue,
    text: String,
): Boolean =
    when (field) {
        SetValue.Reps -> SetEntryInput.reps(text) != null
        SetValue.Weight -> SetEntryInput.weightKg(text) != null
    }

/**
 * The unit after the number and `Körper` while the weight is empty, drawn on top of the raw text:
 * the field's value stays the digits the parser reads and the cursor never lands in the unit.
 */
private class SetUnitText(
    private val unit: String,
    private val placeholder: String,
    private val muted: Color,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val shown =
            if (text.isNotEmpty()) {
                buildAnnotatedString {
                    append(text)
                    // A half-typed `62,` shows no unit yet.
                    if (text.last().isDigit()) {
                        withStyle(SpanStyle(color = muted)) { append(unit) }
                    }
                }
            } else {
                AnnotatedString(placeholder, SpanStyle(color = muted))
            }
        return TransformedText(shown, clamped(text.length))
    }

    /** The cursor stays in the raw text; a tap on the drawn unit lands at its end. */
    private fun clamped(length: Int): OffsetMapping =
        object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = offset

            override fun transformedToOriginal(offset: Int): Int = offset.coerceAtMost(length)
        }
}
