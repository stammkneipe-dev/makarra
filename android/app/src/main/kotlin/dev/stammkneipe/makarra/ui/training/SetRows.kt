package dev.stammkneipe.makarra.ui.training

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DefaultWatchFlow
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.MAX_WARMUP_SETS
import dev.stammkneipe.makarra.model.MAX_WORK_SETS
import dev.stammkneipe.makarra.model.PlateSettings
import dev.stammkneipe.makarra.model.Plates
import dev.stammkneipe.makarra.model.SetEffort
import dev.stammkneipe.makarra.model.SetPath
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.canCopyPrevious
import dev.stammkneipe.makarra.model.canMoveExercise
import dev.stammkneipe.makarra.model.canSuggestWarmups
import dev.stammkneipe.makarra.model.isCardioEntry
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.Stepper
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.effortValue
import dev.stammkneipe.makarra.ui.kraftChipColors
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.rpeText
import dev.stammkneipe.makarra.ui.setTypeLabel

/**
 * One exercise of the live workout: its name with the ⋮ menu, and one row per set, warm-ups first as the
 * draft orders them. Superset work sets are labelled `A1`, `B1` by [DefaultWatchFlow.label].
 */
@Composable
internal fun ExerciseCard(
    index: Int,
    draft: WorkoutDraft,
    actions: LiveActions,
    plates: PlateSettings = PlateSettings(),
    handlers: ExerciseListHandlers =
        ExerciseListHandlers(add = {}, swap = {}, info = {}),
) {
    val exercise = draft.exercises[index]
    val supersets = DefaultWatchFlow.blocks(draft.exercises).filter { it.size > 1 }
    val groupIndex = supersets.indexOfFirst { index in it }
    val choices =
        menuChoices(
            draft,
            index,
            inSuperset = groupIndex >= 0,
            canRememberSettings = handlers.canRememberSettings,
        )
    val next = DefaultWatchFlow.nextOpenSet(draft.exercises)
    Column {
        ExerciseCardHeader(exercise, groupIndex, choices, actions, handlers)
        Column(
            Modifier
                .clip(Dash.cardRadius)
                .background(MaterialTheme.colorScheme.surface),
        ) {
            exercise.sets.forEachIndexed { setIndex, set ->
                val path = SetPath(index, setIndex)
                val label = DefaultWatchFlow.label(path, draft.exercises) ?: setLabel(exercise, set)
                key(set.id) {
                    if (setIndex > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SetSurface(if (set.usesStopwatch && !set.done) label else null, next == path) {
                        if (set.usesStopwatch) {
                            StopwatchRow(
                                label,
                                set,
                                stopwatchPhase(set, draft.stopwatch),
                                onStart = { actions.startStopwatch(exercise.id, set.id) },
                                onStop = actions::completeStopwatch,
                            )
                        } else {
                            RepSetRow(label, path, actions, handlers.editor, draft)
                            val kg = set.weightKg
                            if (!set.done && exercise.equipment == ExerciseEquipment.Barbell && kg != null) {
                                PlatesCaption(Plates.perSide(kg, plates.barKg, plates.enabledPlatesKg), plates)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal const val SET_TRANSITION_MS = 240
private const val HALF_TURN = 180f

@Composable
private fun SetSurface(
    openLabel: String?,
    next: Boolean,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint by animateColorAsState(
        if (next) colors.primaryContainer else Color.Transparent,
        tween(SET_TRANSITION_MS),
        label = "next set",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .background(tint)
            .animateContentSize(tween(SET_TRANSITION_MS))
            .padding(start = Dash.pad),
    ) {
        if (openLabel != null || next) {
            FlowRow(
                Modifier.padding(top = Dash.row, end = Dash.pad),
                horizontalArrangement = Arrangement.spacedBy(Dash.gap),
            ) {
                if (openLabel != null) Text(openLabel, style = MaterialTheme.typography.labelLarge)
                if (next) {
                    Text(
                        stringResource(R.string.training_next_set),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                    )
                }
            }
        }
        content()
    }
}

/** What the ⋮ menu can do for one exercise; the screen builds it from the draft and the model. */
internal data class MenuActions(
    val linkNext: () -> Unit,
    val unlink: () -> Unit,
    val suggestWarmups: () -> Unit,
    val swap: () -> Unit,
    val addWorkSet: () -> Unit = {},
    val addWarmupSet: () -> Unit = {},
    val changeRest: () -> Unit = {},
    val rememberSettings: () -> Unit = {},
    val move: (ExerciseMove) -> Unit = {},
)

/** What the menu of one exercise offers; the screen decides from the draft (issue #158, iOS parity). */
internal data class MenuChoices(
    val canLinkNext: Boolean,
    val inSuperset: Boolean,
    val canSuggestWarmups: Boolean,
    val canSwap: Boolean,
    val isCardio: Boolean = false,
    val offersWarmupRamp: Boolean = true,
    val canAddWorkSet: Boolean = true,
    val canAddWarmupSet: Boolean = true,
    val canChangeRest: Boolean = true,
    val canRememberSettings: Boolean = false,
    val moves: List<ExerciseMove> = emptyList(),
)

/** The choices of one exercise: cardio only moves; strength offers warm-ups, sets, rest, swap and link. */
private fun menuChoices(
    draft: WorkoutDraft,
    index: Int,
    inSuperset: Boolean,
    canRememberSettings: Boolean,
): MenuChoices {
    val exercise = draft.exercises[index]
    val next = draft.exercises.getOrNull(index + 1)
    val joined = exercise.superset != null && next?.superset == exercise.superset
    val cardio = exercise.isCardioEntry()
    val reps = !cardio && exercise.kind == ExerciseKind.Strength && exercise.measure == ExerciseMeasure.Reps
    return MenuChoices(
        canLinkNext = next != null && !joined && !cardio && !next.isCardioEntry(),
        inSuperset = inSuperset,
        canSuggestWarmups = reps && canSuggestWarmups(exercise),
        canSwap =
            !cardio &&
                exercise.sets.any { !it.done },
        isCardio = cardio,
        offersWarmupRamp = reps,
        canAddWorkSet = !cardio && exercise.sets.count { !it.warmup } < MAX_WORK_SETS,
        canAddWarmupSet = !cardio && exercise.sets.count { it.warmup } < MAX_WARMUP_SETS,
        canChangeRest = !cardio,
        canRememberSettings = canRememberSettings && !cardio,
        moves = ExerciseMove.entries.filter { canMoveExercise(draft, exercise.id, it) },
    )
}

/** "Satz 2" or "Aufwärmen 1", counted by position inside the warm-ups or the work sets. */
@Composable
internal fun setLabel(
    exercise: DraftExercise,
    set: DraftSet,
): String {
    val number = exercise.sets.filter { it.warmup == set.warmup }.indexOfFirst { it.id == set.id } + 1
    return stringResource(if (set.warmup) R.string.training_warmup_label else R.string.training_set_label, number)
}

/** A done set is read-only; the check stays in the same trailing column. */
@Composable
private fun RepSetRow(
    label: String,
    path: SetPath,
    actions: LiveActions,
    editor: SetEditor,
    draft: WorkoutDraft,
) {
    val exercise = draft.exercises[path.exercise]
    val set = exercise.sets[path.set]
    var showsEffort by remember(set.id, set.done) { mutableStateOf(false) }
    val reps = stringResource(R.string.training_reps_value, set.reps)
    val weight = weightText(set.weightKg)
    val selected = editor.current?.takeIf { it.exercise == exercise.id && it.set == set.id }
    val stacked = LocalDensity.current.fontScale >= STACK_SET_TEXT
    if (stacked) {
        SetHeading(label, set, showsEffort, Modifier.padding(top = Dash.row)) { showsEffort = !showsEffort }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = Dash.unit)
            // The editing bar above the list grows with its content and the keyboard; report this
            // row's place so the screen can keep it above the bar.
            .onGloballyPositioned { if (selected != null) editor.reveal(set.id, it.boundsInWindow()) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!stacked) {
            SetHeading(label, set, showsEffort, Modifier.weight(1f)) { showsEffort = !showsEffort }
        }
        SetValues(
            reps,
            weight,
            selected?.field,
            Modifier.weight(VALUE_COLUMNS_RATIO),
            if (set.done) {
                null
            } else {
                { editor.select(SetSelection(exercise.id, set.id, it)) }
            },
        )
        DoneButton(set.done, label) { actions.toggle(exercise.id, set.id) }
    }
    if (!set.done && showsEffort) EffortRow(set, actions, exercise, draft, editor)
}

private const val STACK_SET_TEXT = 1.4f
private const val WEIGHT_COLUMN_RATIO = 1.5f
private const val VALUE_COLUMNS_RATIO = 1.4f

/** Like iOS LiveSetRow, show values in fixed columns and expose one adjuster on demand. */
@Composable
private fun SetValues(
    reps: String,
    weight: String,
    selected: SetValue?,
    modifier: Modifier,
    onSelect: ((SetValue) -> Unit)?,
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SetValue.entries.forEach { value ->
            val cell = Modifier.weight(if (value == SetValue.Reps) 1f else WEIGHT_COLUMN_RATIO)
            val text = if (value == SetValue.Reps) reps else weight
            val style =
                MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                )
            if (onSelect == null) {
                Text(
                    text,
                    cell,
                    textAlign = TextAlign.Center,
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val active = selected == value
                Surface(
                    selected = active,
                    onClick = { onSelect(value) },
                    color = if (active) dashColors().kraftFill else dashColors().stepper,
                    contentColor = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                    shape = Dash.controlRadius,
                    modifier = cell.heightIn(min = Dash.touchTarget),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(text, style = style, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** Set type chips and RPE/RIR steppers of one open set; shown only while the row is expanded. */
@Composable
private fun EffortRow(
    set: DraftSet,
    actions: LiveActions,
    exercise: DraftExercise,
    draft: WorkoutDraft,
    editor: SetEditor,
) {
    FlowRow(
        Modifier.padding(end = Dash.pad, bottom = Dash.row),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
    ) {
        if (canCopyPrevious(draft, exercise.id, set.id)) {
            TextButton(onClick = { actions.copyPrevious(exercise.id, set.id) }) {
                Text(stringResource(R.string.training_copy_previous))
            }
        }
        TextButton(onClick = { actions.toggleWarmup(exercise.id, set.id) }) {
            Text(stringResource(if (set.warmup) R.string.training_as_work_set else R.string.training_as_warmup))
        }
        if (!set.done && exercise.sets.size > 1) {
            TextButton(onClick = {
                // The adjuster acts on this set; it closes with the row instead of pointing at nothing.
                if (editor.current?.set == set.id) editor.close()
                actions.removeSet(exercise.id, set.id)
            }) { Text(stringResource(R.string.training_remove_set), color = MaterialTheme.colorScheme.error) }
        }
    }
    FlowRow(Modifier.padding(end = Dash.pad), horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
        SetType.entries.forEach { type ->
            FilterChip(
                selected = set.setType == type,
                colors = kraftChipColors(),
                onClick = { actions.editEffort(exercise.id, set.id, type, set.rpe, set.rir) },
                label = { Text(setTypeLabel(type)) },
            )
        }
    }
    // Two equal columns: a half step widens only the value, never the other stepper's line.
    Row(
        Modifier.fillMaxWidth().padding(end = Dash.pad, bottom = Dash.row),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Stepper(
                effortValue(R.string.training_rpe_value, set.rpe?.let(::rpeText)),
                stringResource(R.string.training_rpe_minus) to stringResource(R.string.training_rpe_plus),
                canDecrease = set.rpe != null,
            ) { step ->
                actions.editEffort(exercise.id, set.id, set.setType, SetEffort.steppedRpe(set.rpe, step), set.rir)
            }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Stepper(
                effortValue(R.string.training_rir_value, set.rir?.toString()),
                stringResource(R.string.training_rir_minus) to stringResource(R.string.training_rir_plus),
                canDecrease = set.rir != null,
            ) { step ->
                val current = set.rir
                val rir = if (current == null) DEFAULT_RIR else (current + step).coerceIn(RIR_MIN, RIR_MAX)
                actions.editEffort(exercise.id, set.id, set.setType, set.rpe, rir)
            }
        }
    }
}

@Composable
private fun SetHeading(
    label: String,
    set: DraftSet,
    expanded: Boolean,
    modifier: Modifier,
    toggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (set.done) {
        Text(label, modifier, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        return
    }
    val options = stringResource(R.string.training_set_options)
    Row(
        modifier
            .wrapContentWidth(Alignment.Start)
            .widthIn(min = Dash.touchTarget)
            .heightIn(min = Dash.touchTarget)
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = options, onClick = toggle)
            .semantics {
                customActions =
                    listOf(
                        CustomAccessibilityAction(options) {
                            toggle()
                            true
                        },
                    )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge)
        Icon(
            painterResource(R.drawable.ic_expand),
            contentDescription = options,
            tint = if (set.hasEffort || expanded) colors.primary else colors.onSurfaceVariant,
            modifier = Modifier.rotate(if (expanded) HALF_TURN else 0f),
        )
    }
}

@Composable
private fun DoneButton(
    done: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    val state = stringResource(if (done) R.string.training_set_done else R.string.training_set_open)
    val description = stringResource(R.string.training_set_toggle, label)
    val colors = MaterialTheme.colorScheme
    IconToggleButton(
        checked = done,
        onCheckedChange = { onClick() },
        modifier =
            Modifier.size(Dash.largeTarget).semantics {
                contentDescription = description
                stateDescription = state
            },
    ) {
        if (done) {
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = colors.surface,
                modifier = Modifier.size(Dash.section).background(colors.onSurface, CircleShape).padding(Dash.unit),
            )
        } else {
            Box(Modifier.size(Dash.section).border(2.dp, colors.outline, CircleShape))
        }
    }
}

@Composable
internal fun weightText(weightKg: Double?): String =
    if (weightKg == null) {
        stringResource(R.string.training_bodyweight)
    } else {
        stringResource(R.string.training_kg, kg(weightKg, currentLocale()))
    }

private const val RIR_MIN = 0
private const val RIR_MAX = 10
private const val DEFAULT_RIR = 2
