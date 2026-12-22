package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DEFAULT_REST_SECONDS
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateSet
import dev.stammkneipe.makarra.model.TemplateWeights
import dev.stammkneipe.makarra.ui.Stepper
import dev.stammkneipe.makarra.ui.SwipeAction
import dev.stammkneipe.makarra.ui.SwipeRow
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.training.clock
import dev.stammkneipe.makarra.ui.training.kg

/**
 * #160: title, notes, weekday chips (empty is a plain template), weights, pause, exercises. A failed save,
 * a 409 `exercise_kind` included, shows the server's message under the form and keeps every field.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun TemplateEditorScreen(
    state: TemplateEditorState,
    actions: TemplateEditorActions,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            val title = if (state.editingId == null) R.string.planning_template_new else R.string.planning_template_edit
            TopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    TextButton(
                        onClick = actions::save,
                        enabled = state.canSave,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.planning_save)) }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val status = state.status
            if (status is TemplateStatus.Failed) FailureText(status.failure)
            Fields(state, actions)
            state.exercises.forEachIndexed { index, exercise ->
                val joined =
                    exercise.superset != null && state.exercises.getOrNull(index + 1)?.superset == exercise.superset
                val inSuperset =
                    exercise.superset != null &&
                        supersetRun(state.exercises.map { it.superset }, index).size > 1
                ExerciseCard(
                    index,
                    exercise,
                    state,
                    actions,
                    SupersetLink(hasNext = index + 1 < state.exercises.size, joined = joined, inSuperset = inSuperset),
                )
            }
            OutlinedButton(onClick = actions::addExercise, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.planning_add_exercise))
            }
        }
    }
}

@Composable
private fun Fields(
    state: TemplateEditorState,
    actions: TemplateEditorActions,
) {
    OutlinedTextField(
        value = state.title,
        onValueChange = { text -> actions.change { it.copy(title = text.take(TemplateEditorState.TITLE_MAX)) } },
        label = { Text(stringResource(R.string.planning_template_title)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.notes,
        onValueChange = { text -> actions.change { it.copy(notes = text.take(NOTES_MAX)) } },
        label = { Text(stringResource(R.string.planning_template_notes)) },
        modifier = Modifier.fillMaxWidth(),
    )
    Text(stringResource(R.string.planning_weekdays), style = MaterialTheme.typography.labelLarge)
    WeekdayChips(state.weekdays, actions::toggleDay)
    Text(
        stringResource(
            if (state.weekdays.isEmpty()) R.string.planning_weekdays_none else R.string.planning_weekdays_routine,
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(stringResource(R.string.planning_weights), style = MaterialTheme.typography.labelLarge)
    val options = listOf(TemplateWeights.Progressive, TemplateWeights.Fixed)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == state.weights,
                onClick = { actions.change { it.copy(weights = option) } },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                val label =
                    when (option) {
                        TemplateWeights.Progressive -> R.string.planning_weights_progressive
                        TemplateWeights.Fixed -> R.string.planning_weights_fixed
                    }
                Text(stringResource(label))
            }
        }
    }
    if (state.weekdays.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.planning_paused), Modifier.weight(1f))
            Switch(
                checked = state.paused,
                onCheckedChange = { paused -> actions.change { it.copy(paused = paused) } },
            )
        }
    }
}

/** What the superset controls of one exercise card offer, decided by the editor screen. */
private data class SupersetLink(
    val hasNext: Boolean,
    val joined: Boolean,
    val inSuperset: Boolean,
)

/** Which set a row edits: an exercise, a set inside it, and whether it is a warm-up. */
private data class SetTarget(
    val exerciseIndex: Int,
    val setIndex: Int,
    val warmup: Boolean,
)

/**
 * One exercise, iOS `PlanEditor` row and `PlanItemEditor`: swipe from the end removes it; a long press on the
 * title (or the ⋮ button) opens the superset link and the moves, like the iOS context menu. Sets, reps,
 * "Pause" and weight follow in the iOS order.
 */
@Composable
private fun ExerciseCard(
    index: Int,
    exercise: TemplateExercise,
    state: TemplateEditorState,
    actions: TemplateEditorActions,
    link: SupersetLink,
) {
    val name = exercise.exerciseDisplayName
    val remove = SwipeAction(stringResource(R.string.planning_remove_exercise, name), { actions.remove(index) }, true)
    val moves = ExerciseMove.entries.filter { state.canMove(index, it) }
    SwipeRow(end = remove) {
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CardHeader(name, CardMenu(index, link, moves), actions)
                if (link.inSuperset) {
                    Text(
                        stringResource(R.string.planning_superset_member, name),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                val first = exercise.sets.firstOrNull()
                val target =
                    when {
                        first == null -> ""
                        first.durationS != null -> stringResource(R.string.planning_seconds, first.durationS ?: 0)
                        else -> stringResource(R.string.planning_reps, first.reps)
                    }
                Stepper(stringResource(R.string.planning_sets, exercise.sets.size), name) { actions.sets(index, it) }
                Stepper(target, name) { actions.target(index, it) }
                val rest = first?.restSeconds ?: DEFAULT_REST_SECONDS
                val restLabel = stringResource(R.string.planning_rest, clock(rest))
                Stepper(restLabel, stringResource(R.string.planning_rest_of, name)) { actions.rest(index, it) }
                if (!exercise.timed) {
                    val weightKg = first?.weightKg
                    val bodyweight = stringResource(R.string.planning_bodyweight)
                    val weight = weightKg?.let { "${kg(it, currentLocale())} kg" } ?: bodyweight
                    Stepper(weight, name) { actions.weight(index, it) }
                }
                exercise.warmupSets.forEachIndexed { setIndex, set ->
                    SetRow(SetTarget(index, setIndex, warmup = true), set, exercise, actions)
                }
                exercise.sets.forEachIndexed { setIndex, set ->
                    SetRow(SetTarget(index, setIndex, warmup = false), set, exercise, actions)
                }
                AddSetRow(index, exercise, actions)
            }
        }
    }
}

/** What the menu of one exercise card offers: its superset link and the moves that change the order. */
private data class CardMenu(
    val index: Int,
    val link: SupersetLink,
    val moves: List<ExerciseMove>,
)

/** The exercise name, long-pressable like the iOS row, and the ⋮ button that opens the same menu. */
@OptIn(ExperimentalFoundationApi::class) // combinedClickable for the long press, as on iOS.
@Composable
private fun CardHeader(
    name: String,
    menu: CardMenu,
    actions: TemplateEditorActions,
) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            name,
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .combinedClickable(onClick = {}, onLongClick = { open = true })
                .padding(vertical = 12.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        Box {
            IconButton(onClick = { open = true }) {
                Icon(
                    painterResource(R.drawable.ic_more),
                    contentDescription = stringResource(R.string.planning_exercise_actions, name),
                )
            }
            ExerciseMenu(open, menu, actions) { open = false }
        }
    }
}

/** The iOS context menu of a plan item: link or unlink, then the moves that change the order. */
@Composable
private fun ExerciseMenu(
    open: Boolean,
    menu: CardMenu,
    actions: TemplateEditorActions,
    onDismiss: () -> Unit,
) {
    val index = menu.index
    val link = menu.link
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        if (link.inSuperset) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.planning_unlink)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_link_off), contentDescription = null) },
                onClick = {
                    onDismiss()
                    actions.unlink(index)
                },
            )
        } else if (link.hasNext && !link.joined) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.planning_link_next)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_link), contentDescription = null) },
                onClick = {
                    onDismiss()
                    actions.linkNext(index)
                },
            )
        }
        templateMoves.filter { (move, _, _) -> move in menu.moves }.forEach { (move, icon, label) ->
            DropdownMenuItem(
                text = { Text(stringResource(label)) },
                leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
                onClick = {
                    onDismiss()
                    actions.move(index, move)
                },
            )
        }
    }
}

private val templateMoves =
    listOf(
        Triple(ExerciseMove.Top, R.drawable.ic_move_top, R.string.training_menu_move_top),
        Triple(ExerciseMove.Up, R.drawable.ic_move_up, R.string.training_menu_move_up),
        Triple(ExerciseMove.Down, R.drawable.ic_move_down, R.string.training_menu_move_down),
    )

/** "+ Satz" always; "+ Aufwärmsatz" only where warm-ups make sense (never on a timed exercise). */
@Composable
private fun AddSetRow(
    index: Int,
    exercise: TemplateExercise,
    actions: TemplateEditorActions,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { actions.addSet(index) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.planning_add_set))
        }
        if (exercise.canWarmup) {
            TextButton(onClick = { actions.addSet(index, warmup = true) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.planning_add_warmup))
            }
        }
    }
}

/** One set of an exercise: its own target and weight steppers, and removing it. Warm-ups read "Aufwärmen 1". */
@Composable
private fun SetRow(
    target: SetTarget,
    set: dev.stammkneipe.makarra.model.TemplateSet,
    exercise: TemplateExercise,
    actions: TemplateEditorActions,
) {
    val name = exercise.exerciseDisplayName
    val label =
        stringResource(
            if (target.warmup) R.string.planning_warmup_label else R.string.planning_set_label,
            target.setIndex + 1,
        )
    val spoken = "$name, $label"
    val targetValue =
        if (set.durationS != null) {
            stringResource(R.string.planning_seconds, set.durationS ?: 0)
        } else {
            stringResource(R.string.planning_reps, set.reps)
        }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        IconButton(
            onClick = { actions.removeSet(target.exerciseIndex, target.setIndex, target.warmup) },
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.planning_remove_set, spoken),
            )
        }
    }
    Stepper(targetValue, spoken) { actions.setTarget(target.exerciseIndex, target.setIndex, it, target.warmup) }
    if (!exercise.timed) {
        val bodyweight = stringResource(R.string.planning_bodyweight)
        val weight = set.weightKg?.let { "${kg(it, currentLocale())} kg" } ?: bodyweight
        Stepper(weight, spoken) { actions.setWeight(target.exerciseIndex, target.setIndex, it, target.warmup) }
    }
}

/** A value with − and + buttons. Each button says what it changes, for TalkBack. */
@Composable
private fun Stepper(
    value: String,
    exercise: String,
    onStep: (Int) -> Unit,
) {
    val less = stringResource(R.string.planning_less, value, exercise)
    val more = stringResource(R.string.planning_more, value, exercise)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = { onStep(-1) },
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = less },
        ) { Text("−") }
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        TextButton(
            onClick = { onStep(1) },
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = more },
        ) { Text("+") }
    }
}

/** `notes` max length of `TemplateCreate` in openapi.json. */
private const val NOTES_MAX = 2000
