package dev.stammkneipe.makarra.ui.programs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ProgramRunPatch
import dev.stammkneipe.makarra.model.ProgramRunStatus
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.PlanCaption
import dev.stammkneipe.makarra.ui.planning.PlanHeading
import dev.stammkneipe.makarra.ui.planning.PlanLink
import dev.stammkneipe.makarra.ui.planning.PlanMasthead
import dev.stammkneipe.makarra.ui.planning.WeekdayChips
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle

/**
 * The "Trainingsplan" section of the Kraft tab, iOS `ProgramSection`: "Trainingsplan wählen" without a run,
 * the run card with "Training starten" and its menu while one runs, the summary once it is done. Nothing
 * until the run was read once, so a failed read leaves the rest of the tab usable.
 */
@Composable
fun ProgramSection(
    state: ProgramListState,
    actions: ProgramSectionActions,
) {
    if (!state.runLoaded) return
    Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        DashSectionTitle(stringResource(R.string.programs_section))
        state.failure?.let { failure ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { FailureText(failure) }
                TextButton(onClick = actions::dismissFailure, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                    Text(stringResource(R.string.planning_ok))
                }
            }
        }
        val run = state.run
        when (run?.status) {
            null -> PlanLink(stringResource(R.string.programs_choose), "", actions::choose)
            ProgramRunStatus.Active -> RunCard(run, state, actions)
            ProgramRunStatus.Completed, ProgramRunStatus.Ended -> CompletionCard(run, state, actions)
        }
    }
    val repeat = state.repeat
    when (repeat) {
        RepeatState.Closed -> Unit
        is RepeatState.Editing -> RepeatSheet(repeat, actions)
        is RepeatState.NeedsReplace ->
            AlertDialog(
                onDismissRequest = actions::closeRepeat,
                title = { Text(stringResource(R.string.programs_replace_title)) },
                text = { Text(stringResource(R.string.programs_replace_text)) },
                confirmButton = {
                    TextButton(onClick = actions::confirmRepeatReplace) {
                        Text(stringResource(R.string.programs_replace_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = actions::closeRepeat) { Text(stringResource(R.string.programs_cancel)) }
                },
            )
    }
}

/** Title with the menu, week and session with a bar, the next workout, and "Training starten". */
@Composable
private fun RunCard(
    run: ProgramRun,
    state: ProgramListState,
    actions: ProgramSectionActions,
) {
    var editingDays by rememberSaveable { mutableStateOf(false) }
    var confirmingEnd by rememberSaveable { mutableStateOf(false) }
    JournalPanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlanHeading(run.title, Modifier.weight(1f))
            RunMenu(run, state.updating, { editingDays = true }, { confirmingEnd = true }, actions)
        }
        RunProgress(run)
        run.next?.let { next ->
            Text(
                stringResource(R.string.programs_next_title, next.workoutTitle),
                style = MaterialTheme.typography.bodyLarge,
            )
            next.plannedOn?.let { day ->
                Text(
                    dayTitle(day, currentLocale()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (next.deload) {
                val percent = state.program(run.programId)?.deloadLoadPercent?.toInt() ?: DEFAULT_DELOAD_PERCENT
                Text(
                    stringResource(R.string.programs_deload_next, percent),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ProminentButton(
                onClick = actions::startNext,
                enabled = !state.fetchingPlan,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(R.string.training_start)) }
        }
    }
    RunDialogs(run, editingDays, confirmingEnd, { editingDays = false }, { confirmingEnd = false }, actions)
}

/** "Tage ändern" as a sheet and "Plan beenden?" as a confirm, opened from [RunMenu]. */
@Suppress("LongParameterList") // Two dialog flags with their close callbacks, like the iOS card's state.
@Composable
private fun RunDialogs(
    run: ProgramRun,
    editingDays: Boolean,
    confirmingEnd: Boolean,
    closeDays: () -> Unit,
    closeEnd: () -> Unit,
    actions: ProgramSectionActions,
) {
    if (editingDays) {
        DaysSheet(run, onDismiss = closeDays) { days ->
            actions.update(ProgramRunPatch.ChangeDays(days))
            closeDays()
        }
    }
    if (confirmingEnd) {
        AlertDialog(
            onDismissRequest = closeEnd,
            title = { Text(stringResource(R.string.programs_end_title)) },
            text = { Text(stringResource(R.string.programs_replace_text)) },
            confirmButton = {
                TextButton(onClick = {
                    actions.update(ProgramRunPatch.End)
                    closeEnd()
                }) { Text(stringResource(R.string.programs_end_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = closeEnd) { Text(stringResource(R.string.programs_cancel)) } },
        )
    }
}

/** Week and session over a bar; TalkBack reads it as one element: the plan, then its progress. */
@Composable
private fun RunProgress(run: ProgramRun) {
    val progress =
        stringResource(R.string.programs_week, run.currentWeek, run.weeks) + " · " +
            stringResource(R.string.programs_session, run.shownSession, run.sessionsTotal)
    val label = stringResource(R.string.programs_run_label, run.title)
    Column(
        Modifier.clearAndSetSemantics {
            contentDescription = label
            stateDescription = progress
        },
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
    ) {
        Text(
            progress,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearProgressIndicator(
            progress = { run.sessionsDone.toFloat() / maxOf(run.sessionsTotal, 1) },
            modifier = Modifier.fillMaxWidth(),
            color = dashColors().kraftFill,
            trackColor = dashColors().stepper,
        )
    }
}

/** iOS "Plan bearbeiten" menu: Tage ändern, Gewichte mitwachsen lassen (a check), Plan beenden. */
@Composable
private fun RunMenu(
    run: ProgramRun,
    updating: Boolean,
    onDays: () -> Unit,
    onEnd: () -> Unit,
    actions: ProgramSectionActions,
) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, enabled = !updating) {
        Icon(painterResource(R.drawable.ic_more), stringResource(R.string.programs_edit_run))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.programs_change_days)) },
            onClick = {
                open = false
                onDays()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.programs_progressive)) },
            trailingIcon = { Switch(checked = run.progressive, onCheckedChange = null) },
            onClick = {
                open = false
                actions.update(ProgramRunPatch.SetProgressive(!run.progressive))
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.programs_end), color = MaterialTheme.colorScheme.error) },
            onClick = {
                open = false
                onEnd()
            },
        )
    }
}

/** "Tage ändern": no fixed days, or exactly the plan's sessions per week. */
@OptIn(ExperimentalMaterial3Api::class) // ModalBottomSheet is still experimental in Material 3.
@Composable
private fun DaysSheet(
    run: ProgramRun,
    onDismiss: () -> Unit,
    onSave: (List<Int>) -> Unit,
) {
    var form by remember(run.id) { mutableStateOf(ProgramDaysForm.of(run)) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dash.edge)
                .padding(bottom = Dash.section),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.programs_change_days),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton(
                    onClick = { onSave(form.chosen) },
                    enabled = form.valid,
                    modifier = Modifier.heightIn(min = Dash.touchTarget),
                ) { Text(stringResource(R.string.planning_save)) }
            }
            DaysRows(form) { form = it }
        }
    }
}

/** "An festen Tagen trainieren" with the chips and the rule that explains a disabled save (iOS `ProgramDaysRows`). */
@Composable
internal fun DaysRows(
    form: ProgramDaysForm,
    onChange: (ProgramDaysForm) -> Unit,
) {
    SwitchRow(stringResource(R.string.programs_fixed_days), form.fixed) { onChange(form.copy(fixed = it)) }
    if (form.fixed) WeekdayChips(form.days, { onChange(form.toggle(it)) })
    Text(
        when {
            !form.fixed -> stringResource(R.string.programs_days_free)
            form.valid -> stringResource(R.string.programs_days_planned)
            else -> stringResource(R.string.programs_days_pick, form.sessionsPerWeek)
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * A finished run, iOS `ProgramCompletionView`: sessions, weight moved, start to end per main lift, and
 * Wiederholen, Nächster Plan, Schließen. One confirm haptic when it first shows, no confetti.
 */
@Composable
private fun CompletionCard(
    run: ProgramRun,
    state: ProgramListState,
    actions: ProgramSectionActions,
) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(run.id) { haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    val locale = currentLocale()
    val program = state.program(run.programId)
    JournalPanel {
        PlanMasthead {
            PlanCaption(stringResource(R.string.programs_completed))
            PlanHeading(run.title)
        }
        run.summary?.let { summary ->
            Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                val style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")
                Text(stringResource(R.string.programs_sessions_done, summary.sessionsDone), style = style)
                if (summary.volumeKg > 0) {
                    val tonnes = ProgramNumbers.tonnes(summary.volumeKg, locale)
                    Text(stringResource(R.string.programs_moved, tonnes), style = style)
                }
            }
            summary.lifts.forEach { lift ->
                ProgramNumbers.lift(lift, locale)?.let { line ->
                    HorizontalDivider(color = dashColors().hairline)
                    FlowRow(
                        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            lift.exerciseDisplayName,
                            Modifier.padding(end = Dash.row),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        PlanCaption(line)
                    }
                }
            }
            if (program?.equipment.perDumbbell) PlanCaption(stringResource(R.string.programs_per_dumbbell))
        }
        ProminentButton(
            onClick = actions::repeat,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        ) { Text(stringResource(R.string.programs_repeat)) }
        program?.nextProgramId?.let { next ->
            PlanLink(
                title = stringResource(R.string.programs_next_program),
                detail = state.program(next)?.displayTitle.orEmpty(),
                onClick = { actions.openProgram(next) },
            )
        }
        TextButton(
            onClick = { actions.update(ProgramRunPatch.Dismiss) },
            enabled = !state.updating,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        ) { Text(stringResource(R.string.programs_close)) }
    }
}

/** "Wiederholen": the start sheet of the same copy, its end weights filled in and editable. */
@OptIn(ExperimentalMaterial3Api::class) // ModalBottomSheet is still experimental in Material 3.
@Composable
private fun RepeatSheet(
    repeat: RepeatState.Editing,
    actions: ProgramSectionActions,
) {
    val form = repeat.form
    ModalBottomSheet(onDismissRequest = actions::closeRepeat) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dash.edge)
                .padding(bottom = Dash.section),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            PlanHeading(form.title)
            repeat.failure?.let { FailureText(it) }
            DaysRows(form.days) { days -> actions.editRepeat { it.copy(days = days) } }
            SwitchRow(stringResource(R.string.programs_progressive), form.progressive) { on ->
                actions.editRepeat { it.copy(progressive = on) }
            }
            if (form.weights.isNotEmpty()) {
                Text(
                    stringResource(R.string.programs_start_weights),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            form.weights.forEach { field ->
                val bad = field.input == StartWeightInput.Bad
                OutlinedTextField(
                    value = field.text,
                    onValueChange = { text ->
                        actions.editRepeat { current ->
                            current.copy(
                                weights =
                                    current.weights.map {
                                        if (it.exerciseId == field.exerciseId) it.copy(text = text) else it
                                    },
                            )
                        }
                    },
                    label = { Text(stringResource(R.string.programs_weight_field, field.name)) },
                    supportingText = if (bad) ({ Text(stringResource(R.string.programs_weight_invalid)) }) else null,
                    isError = bad,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ProminentButton(
                onClick = actions::sendRepeat,
                enabled = form.canStart && !repeat.sending,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(R.string.programs_start)) }
        }
    }
}

/** A labelled switch row with a 48 dp target. */
@Composable
internal fun SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dash.touchTarget)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** The API default share of a lighter week, when the program is not in the loaded list. */
private const val DEFAULT_DELOAD_PERCENT = 70
