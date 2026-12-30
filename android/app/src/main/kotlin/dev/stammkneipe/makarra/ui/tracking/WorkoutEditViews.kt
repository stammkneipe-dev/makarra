package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetEntryInput
import dev.stammkneipe.makarra.model.WeightText
import dev.stammkneipe.makarra.model.isCardio
import dev.stammkneipe.makarra.model.isTimed
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.SwipeAction
import dev.stammkneipe.makarra.ui.SwipeRow

/** Date and notes in edit mode (iOS `WorkoutMetaSection`): the date saves on pick, the notes on focus loss or Done. */
@Composable
internal fun WorkoutMetaEditor(
    session: Session.Strength,
    today: CalendarDate,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    var notes by rememberSaveable(session.id) { mutableStateOf(session.session.notes.orEmpty()) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        WorkoutDate(session, today, saving, actions::setDate)
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it.take(NOTES_MAX) },
            label = { Text(stringResource(R.string.history_notes)) },
            enabled = !saving || focused,
            shape = Dash.controlRadius,
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier =
                Modifier.fillMaxWidth().onFocusChanged { state ->
                    if (focused && !state.isFocused) actions.setNotes(notes)
                    focused = state.isFocused
                },
        )
    }
}

@Composable
private fun WorkoutDate(
    session: Session.Strength,
    today: CalendarDate,
    saving: Boolean,
    onPick: (CalendarDate) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.tracking_field_date)) { open = true }
            .heightIn(min = Dash.largeTarget)
            .padding(vertical = Dash.unit),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WorkoutDay(session, Modifier.weight(1f))
        Icon(
            painterResource(R.drawable.ic_gym_edit),
            contentDescription = null,
            modifier = Modifier.padding(horizontal = Dash.gap),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
    if (open) {
        TrackingDateDialog(session.performedOn, today, onDismiss = { open = false }) {
            if (!saving) onPick(it)
        }
    }
}

/**
 * One exercise in edit mode (iOS `EditableExerciseSection`): the header with superset link, move menu and
 * remove; one row per set (swipe from the end deletes, from the start switches warm-up and work set); then
 * "Satz hinzufügen" and "Aufwärmsatz hinzufügen".
 */
@Composable
internal fun ExerciseEditor(
    entry: SessionExercise,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    var confirmingRemove by rememberSaveable(entry.id) { mutableStateOf(false) }
    val name = entry.exerciseDisplayName
    Column {
        HorizontalDivider()
        FlowRow(
            Modifier.fillMaxWidth().padding(top = Dash.gap),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            ExerciseHeading(entry, actions.letter(entry.id))
            Row {
                SupersetButton(entry, saving, actions)
                MoveMenu(entry, saving, actions)
                IconButton(onClick = { confirmingRemove = true }, enabled = !saving) {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        contentDescription = stringResource(R.string.history_remove_exercise, name),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        entry.warmupSets.forEachIndexed { index, set ->
            key(set.id) {
                EditableSet(entry, set, setLabel(true, false, index + 1), saving, actions)
            }
        }
        entry.sets.forEachIndexed { index, set ->
            key(set.id) {
                EditableSet(entry, set, setLabel(false, entry.isCardio, index + 1), saving, actions)
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(top = Dash.row),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = { actions.addSet(entry.id) }, enabled = !saving) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                Text(stringResource(R.string.history_add_set), Modifier.padding(start = Dash.unit))
            }
            if (!entry.isCardio) {
                TextButton(onClick = { actions.addWarmup(entry.id) }, enabled = !saving) {
                    Text(stringResource(R.string.history_add_warmup))
                }
            }
        }
    }
    if (confirmingRemove) {
        RemoveExerciseDialog(name, onDismiss = { confirmingRemove = false }) {
            confirmingRemove = false
            actions.deleteExercise(entry.id)
        }
    }
}

@Composable
private fun RemoveExerciseDialog(
    name: String,
    onDismiss: () -> Unit,
    onRemove: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_remove_exercise_title, name)) },
        text = { Text(stringResource(R.string.history_remove_exercise_text)) },
        confirmButton = {
            TextButton(onClick = onRemove) {
                Text(stringResource(R.string.history_remove), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.history_cancel)) }
        },
    )
}

/** "Supersatz auflösen" in a group, else "Mit nächster Übung verbinden" when the link is allowed (ADR-012). */
@Composable
private fun SupersetButton(
    entry: SessionExercise,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    when {
        actions.letter(entry.id) != null ->
            IconButton(onClick = { actions.unlink(entry.id) }, enabled = !saving) {
                Icon(
                    painterResource(R.drawable.ic_link_off),
                    contentDescription = stringResource(R.string.history_unlink),
                )
            }
        actions.canLink(entry.id) ->
            IconButton(onClick = { actions.link(entry.id) }, enabled = !saving) {
                Icon(painterResource(R.drawable.ic_link), contentDescription = stringResource(R.string.history_link))
            }
    }
}

/** "An den Anfang", "Nach oben", "Nach unten" where the exercise can go (issue #92). */
@Composable
private fun MoveMenu(
    entry: SessionExercise,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    val allowed = moves.filter { (move, _, _) -> actions.canMove(entry.id, move) }
    if (allowed.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = !saving) {
            Icon(
                painterResource(R.drawable.ic_swap_vert),
                contentDescription = stringResource(R.string.history_move, entry.exerciseDisplayName),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            allowed.forEach { (move, icon, label) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
                    onClick = {
                        open = false
                        actions.move(entry.id, move)
                    },
                )
            }
        }
    }
}

/** One set row with the iOS swipes: from the end deletes it, from the start switches its role. */
@Composable
private fun EditableSet(
    entry: SessionExercise,
    set: SetEntry,
    label: String,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    val delete = SwipeAction(stringResource(R.string.history_delete_set, label), { actions.deleteSet(set.id) }, true)
    val role =
        if (entry.isCardio) {
            null
        } else {
            val text = stringResource(if (set.warmup) R.string.history_as_work_set else R.string.history_as_warmup)
            SwipeAction(text, { actions.toggleWarmup(set.id) })
        }
    SwipeRow(start = role.takeUnless { saving }, end = delete.takeUnless { saving }) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxWidth().padding(vertical = Dash.unit)) {
                when {
                    entry.isCardio -> CardioRow(set, label, saving, actions)
                    entry.isTimed -> HoldRow(set, label, saving, actions)
                    else -> RepRow(set, label, saving, actions)
                }
            }
        }
    }
}

internal fun weightText(weightKg: Double): String = if (weightKg == 0.0) "" else WeightText.exact(weightKg)

/** Empty is bodyweight; `62,5` and `62.5` both read as 62.5; out of 0…500 is unreadable. */
internal fun weightInput(text: String): Double? {
    if (text.isBlank()) return 0.0
    return SetEntryInput.weightKg(text)
}

private const val NOTES_MAX = 2000
