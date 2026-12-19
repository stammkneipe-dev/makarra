package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import dev.stammkneipe.makarra.model.SetPath
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.canCopyPrevious
import dev.stammkneipe.makarra.model.canMoveExercise
import dev.stammkneipe.makarra.model.canSuggestWarmups
import dev.stammkneipe.makarra.model.isCardioEntry
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.Stepper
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
    val colors = MaterialTheme.colorScheme
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(HAIRLINE, colors.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        ExerciseCardHeader(exercise, groupIndex, choices, actions, handlers)
        exercise.sets.forEachIndexed { setIndex, set ->
            val path = SetPath(index, setIndex)
            val label = DefaultWatchFlow.label(path, draft.exercises) ?: setLabel(exercise, set)
            SetSurface(if (set.done) null else label, next == path) {
                if (set.usesStopwatch) {
                    StopwatchRow(
                        label,
                        set,
                        stopwatchPhase(set, draft.stopwatch),
                        onStart = { actions.startStopwatch(exercise.id, set.id) },
                        onStop = actions::completeStopwatch,
                    )
                } else {
                    RepSetRow(label, set, actions, exercise, plates, draft)
                }
            }
        }
    }
}

@Composable
private fun SetSurface(
    openLabel: String?,
    next: Boolean,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    HorizontalDivider(color = colors.outlineVariant)
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (next) colors.primaryContainer else Color.Transparent)
            .padding(start = Dash.pad),
    ) {
        if (openLabel != null) {
            FlowRow(
                Modifier.padding(top = Dash.row, end = Dash.pad),
                horizontalArrangement = Arrangement.spacedBy(Dash.gap),
            ) {
                Text(openLabel, style = MaterialTheme.typography.labelLarge)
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

/** Reps and weight steppers and the done button (issue #155 step 5). A done set is read-only. */
@Suppress("LongParameterList") // The row edits one set with its exercise, draft, actions and plates.
@Composable
private fun RepSetRow(
    label: String,
    set: DraftSet,
    actions: LiveActions,
    exercise: DraftExercise,
    plates: PlateSettings,
    draft: WorkoutDraft,
) {
    val edit = { reps: Int, weight: Double? -> actions.edit(exercise.id, set.id, reps, weight) }
    // Set type, RPE and RIR stay behind this toggle (issue #288), so the default row is unchanged.
    var showsEffort by remember(set.id) { mutableStateOf(false) }
    // The label sits above the controls: beside them a narrow phone squeezes it to one letter per line.
    Column {
        SetControls(
            label,
            set,
            edit,
            onToggleEffort = { showsEffort = !showsEffort },
        ) {
            Spacer(Modifier.weight(1f))
            DoneButton(set.done, label) { actions.toggle(exercise.id, set.id) }
        }
        if (showsEffort && !set.done) EffortRow(set, actions, exercise, draft)
        // The barbell plates follow the stepper live (ADR-029); done sets show nothing.
        val weightKg = set.weightKg
        if (!set.done && exercise.equipment == ExerciseEquipment.Barbell && weightKg != null) {
            PlatesCaption(Plates.perSide(weightKg, plates.barKg, plates.enabledPlatesKg), plates)
        }
    }
}

/** Reserve the trailing target before wrapping the pair of steppers, even at large font sizes. */
@Composable
private fun SetControls(
    label: String,
    set: DraftSet,
    edit: (Int, Double?) -> Unit,
    onToggleEffort: () -> Unit,
    trailing: @Composable RowScope.() -> Unit,
) {
    val reps = stringResource(R.string.training_reps_value, set.reps)
    val weight = weightText(set.weightKg)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val controls = Modifier.widthIn(max = maxWidth - Dash.largeTarget)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (set.done) {
                CompletedSet(label, reps, weight, controls)
            } else {
                FlowRow(
                    controls.padding(vertical = Dash.row),
                    horizontalArrangement = Arrangement.spacedBy(Dash.row),
                    verticalArrangement = Arrangement.spacedBy(Dash.unit),
                ) {
                    Stepper(
                        reps,
                        stringResource(R.string.training_reps_minus) to stringResource(R.string.training_reps_plus),
                    ) { step -> edit(set.reps + step, set.weightKg) }
                    Stepper(
                        weight,
                        stringResource(R.string.training_weight_minus) to stringResource(R.string.training_weight_plus),
                    ) { step -> edit(set.reps, if (step > 0) heavier(set.weightKg) else lighter(set.weightKg)) }
                    IconButton(onClick = onToggleEffort) {
                        Icon(
                            painterResource(R.drawable.ic_more),
                            contentDescription = stringResource(R.string.training_set_options),
                            tint =
                                if (set.hasEffort) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    }
                }
            }
            trailing()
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
        SetType.entries.forEach { type ->
            FilterChip(
                selected = set.setType == type,
                onClick = { actions.editEffort(exercise.id, set.id, type, set.rpe, set.rir) },
                label = { Text(setTypeLabel(type)) },
            )
        }
        Stepper(
            stringResource(R.string.training_rpe_value, set.rpe?.let(::rpeText) ?: "–"),
            stringResource(R.string.training_rpe_minus) to stringResource(R.string.training_rpe_plus),
            canDecrease = set.rpe != null,
        ) { step ->
            val current = set.rpe
            val rpe =
                if (current == null) DEFAULT_RPE else (current + step * RPE_STEP).coerceIn(RPE_MIN, RPE_MAX)
            actions.editEffort(exercise.id, set.id, set.setType, rpe, set.rir)
        }
        Stepper(
            stringResource(R.string.training_rir_value, set.rir?.toString() ?: "–"),
            stringResource(R.string.training_rir_minus) to stringResource(R.string.training_rir_plus),
            canDecrease = set.rir != null,
        ) { step ->
            val current = set.rir
            val rir = if (current == null) DEFAULT_RIR else (current + step).coerceIn(RIR_MIN, RIR_MAX)
            actions.editEffort(exercise.id, set.id, set.setType, set.rpe, rir)
        }
    }
}

@Composable
private fun CompletedSet(
    label: String,
    reps: String,
    weight: String,
    modifier: Modifier,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            Text(reps, style = MaterialTheme.typography.bodyLarge)
            Text(weight, style = MaterialTheme.typography.bodyLarge)
        }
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
    Checkbox(
        checked = done,
        onCheckedChange = { onClick() },
        colors = CheckboxDefaults.colors(uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant),
        modifier =
            Modifier.size(Dash.largeTarget).semantics {
                contentDescription = description
                stateDescription = state
            },
    )
}

@Composable
private fun weightText(weightKg: Double?): String =
    if (weightKg == null) {
        stringResource(R.string.training_bodyweight)
    } else {
        stringResource(R.string.training_kg, kg(weightKg))
    }

private const val RPE_STEP = 0.5
private const val RPE_MIN = 1.0
private const val RPE_MAX = 10.0
private const val RIR_MIN = 0
private const val RIR_MAX = 10
private const val DEFAULT_RPE = 8.0
private const val DEFAULT_RIR = 2
