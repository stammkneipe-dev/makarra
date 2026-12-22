package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.input.ImeAction
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.WeightText
import dev.stammkneipe.makarra.model.isCardio
import dev.stammkneipe.makarra.model.isTimed
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.SwipeAction
import dev.stammkneipe.makarra.ui.SwipeRow
import dev.stammkneipe.makarra.ui.effortLabel
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.training.clock

/** Date and notes in edit mode (iOS `WorkoutMetaSection`): the date saves on pick, the notes on focus loss or Done. */
@Composable
internal fun MetaCard(
    session: StrengthSession,
    today: CalendarDate,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    var notes by rememberSaveable(session.id) { mutableStateOf(session.notes.orEmpty()) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    DashCard {
        DateField(session.performedOn, today) { if (!saving) actions.setDate(it) }
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it.take(NOTES_MAX) },
            label = { Text(stringResource(R.string.history_notes)) },
            enabled = !saving || focused,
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

/**
 * One exercise in edit mode (iOS `EditableExerciseSection`): the header with superset link, move menu and
 * remove; one row per set (swipe from the end deletes, from the start switches warm-up and work set); then
 * "Satz hinzufügen" and "Aufwärmsatz hinzufügen".
 */
@Composable
internal fun EditableExerciseCard(
    entry: SessionExercise,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    var confirmingRemove by rememberSaveable(entry.id) { mutableStateOf(false) }
    val name = entry.exerciseDisplayName
    DashCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(actions.letter(entry.id), name).joinToString(" · "),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            SupersetButton(entry, saving, actions)
            MoveMenu(entry, saving, actions)
            IconButton(onClick = { confirmingRemove = true }, enabled = !saving) {
                Icon(
                    painterResource(R.drawable.ic_delete),
                    contentDescription = stringResource(R.string.history_remove_exercise, name),
                )
            }
        }
        entry.warmupSets.forEachIndexed { index, set ->
            EditableSet(entry, set, stringResource(R.string.history_warmup_label, index + 1), saving, actions)
        }
        entry.sets.forEachIndexed { index, set ->
            val label =
                stringResource(
                    if (entry.isCardio) R.string.history_interval_label else R.string.history_set_label,
                    index + 1,
                )
            EditableSet(entry, set, label, saving, actions)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            TextButton(onClick = { actions.addSet(entry.id) }, enabled = !saving) {
                Text(stringResource(R.string.history_add_set))
            }
            if (!entry.isCardio) {
                TextButton(onClick = { actions.addWarmup(entry.id) }, enabled = !saving) {
                    Text(stringResource(R.string.history_add_warmup))
                }
            }
        }
    }
    if (confirmingRemove) {
        AlertDialog(
            onDismissRequest = { confirmingRemove = false },
            title = { Text(stringResource(R.string.history_remove_exercise_title, name)) },
            text = { Text(stringResource(R.string.history_remove_exercise_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingRemove = false
                    actions.deleteExercise(entry.id)
                }) { Text(stringResource(R.string.history_remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingRemove = false }) { Text(stringResource(R.string.history_cancel)) }
            },
        )
    }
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
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(vertical = Dash.unit)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    entry.isCardio -> CardioRow(set, label, saving, actions)
                    entry.isTimed -> HoldRow(set, label, saving, actions)
                    else -> RepRow(set, label, saving, actions)
                }
            }
        }
    }
}

/** One read-only line of a logged set: reps × kg, a hold, or an interval, then set type and rating. */
@Composable
internal fun setLine(
    set: SetEntry,
    entry: SessionExercise,
): String {
    val seconds = set.durationS
    val line =
        when {
            entry.isCardio && seconds != null ->
                listOfNotNull(
                    clock(seconds),
                    set.level?.let { stringResource(R.string.training_cardio_level, it) },
                    set.distanceM?.let { stringResource(R.string.training_cardio_distance, it) },
                ).joinToString(" · ")
            seconds != null ->
                stringResource(R.string.history_seconds, seconds) +
                    (set.weightKg.takeIf { it > 0.0 }?.let { " · ${WeightText.display(it, currentLocale())} kg" } ?: "")
            else ->
                stringResource(
                    R.string.tracking_set_reps,
                    set.setNumber,
                    set.reps,
                    oneDecimal(set.weightKg, currentLocale()),
                )
        }
    return effortLabel(set)?.let { "$line · $it" } ?: line
}

internal fun weightText(weightKg: Double): String = if (weightKg == 0.0) "" else WeightText.exact(weightKg)

/** Empty is bodyweight; `62,5` and `62.5` both read as 62.5; out of 0…500 is unreadable. */
internal fun weightInput(text: String): Double? {
    if (text.isBlank()) return 0.0
    return decimal(text)?.takeIf { it in 0.0..MAX_WEIGHT }
}

private const val NOTES_MAX = 2000
private const val MAX_WEIGHT = 500.0
