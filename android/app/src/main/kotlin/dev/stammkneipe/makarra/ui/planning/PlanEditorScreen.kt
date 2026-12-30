package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ReadyWorkout
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.home.LocalHomeEquipment
import dev.stammkneipe.makarra.ui.programs.SwitchRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * "Training planen", iOS `PlanSheet` and `PlanEditor`: step 1 picks a source (own templates or empty),
 * step 2 the title, exercises, and "Wann" (Heute, Datum, Jede Woche). A plan saved for today asks whether
 * to start now. Offline a one-day plan is kept and sent later.
 */
@Composable
fun PlanEditorScreen(
    state: PlanSheetState,
    today: CalendarDate,
    actions: PlanEditorActions,
    onReady: (ReadyWorkout) -> Unit = {},
) {
    val step = state.step
    Scaffold(
        topBar = {
            PlanEditorBar(
                title = stringResource(R.string.planning_plan_title),
                navigation = {
                    IconButton(onClick = actions::close) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.programs_cancel))
                    }
                },
            ) {
                if (step is PlanSheetStep.Editing) PlanSave(step.draft.canSave && !step.saving, actions::save)
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val body = Modifier.padding(padding).fillMaxSize().imePadding()
        when (step) {
            PlanSheetStep.Source -> SourceList(state, SourceActions(actions, onReady), body)
            is PlanSheetStep.Editing -> Editor(step, today, actions, body)
            is PlanSheetStep.SavedToday, PlanSheetStep.Queued, PlanSheetStep.Saved, is PlanSheetStep.Start -> Unit
        }
    }
    when (step) {
        is PlanSheetStep.SavedToday ->
            AlertDialog(
                onDismissRequest = actions::later,
                title = { Text(stringResource(R.string.planning_plan_saved_today)) },
                confirmButton = {
                    TextButton(onClick = { actions.startNow(step.plan) }) {
                        Text(stringResource(R.string.planning_plan_start_now))
                    }
                },
                dismissButton = {
                    TextButton(onClick = actions::later) { Text(stringResource(R.string.planning_plan_later)) }
                },
            )
        PlanSheetStep.Queued ->
            AlertDialog(
                onDismissRequest = actions::later,
                text = { Text(stringResource(R.string.planning_plan_queued)) },
                confirmButton = { TextButton(onClick = actions::later) { Text(stringResource(R.string.planning_ok)) } },
            )
        else -> Unit
    }
}

/**
 * Step 1, iOS `PlanSourceList` in its order: "Letztes Training wiederholen", "Meine Vorlagen", the
 * "Fertige Trainings" that fit "Meine Ausstattung" (ADR-037), the "Vorschläge" for someone without
 * templates, then "Leer".
 */
@Composable
private fun SourceList(
    state: PlanSheetState,
    sources: SourceActions,
    modifier: Modifier,
) {
    val actions = sources.editor
    val resources = LocalResources.current
    val lastTitle = stringResource(R.string.planning_last_workout)
    val equipment = LocalHomeEquipment.current
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(horizontal = Dash.edge, vertical = Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        state.lastWorkout?.let { last ->
            item(key = "repeat") {
                SourceRow(stringResource(R.string.planning_source_repeat), last.exerciseLine()) {
                    actions.repeat(last, lastTitle)
                }
            }
        }
        if (state.templates.isNotEmpty()) {
            item { DashSectionTitle(stringResource(R.string.planning_plan_my_templates)) }
            itemsIndexed(state.templates, key = { _, template -> template.id }) { _, template ->
                SourceRow(
                    template.title,
                    template.exercises.joinToString(" · ") { it.exerciseDisplayName },
                ) { actions.choose(template) }
            }
        }
        readySources(state.ready, equipment, sources.ready)
        if (state.showsStarters) {
            item { DashSectionTitle(stringResource(R.string.planning_source_starters)) }
            itemsIndexed(Starter.entries, key = { _, starter -> starter.name }) { _, starter ->
                val title = stringResource(starter.title)
                SourceRow(title, starter.entries.joinToString(" · ") { resources.getString(it.name) }) {
                    actions.chooseStarter(title, starter.exercises(resources::getString))
                }
            }
            item {
                Text(
                    stringResource(R.string.planning_source_starters_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            SourceRow(
                stringResource(R.string.planning_plan_empty),
                stringResource(R.string.planning_plan_empty_detail),
                actions::chooseEmpty,
            )
        }
    }
}

/** The source step's taps: the editor's, plus "Fertige Trainings" (ADR-037). */
private class SourceActions(
    val editor: PlanEditorActions,
    val ready: (ReadyWorkout) -> Unit,
)

@Composable
internal fun SourceRow(
    title: String,
    detail: String,
    onClick: () -> Unit,
) {
    PlanLink(title, detail, onClick)
}

@Composable
private fun Editor(
    step: PlanSheetStep.Editing,
    today: CalendarDate,
    actions: PlanEditorActions,
    modifier: Modifier,
) {
    val draft = step.draft
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(horizontal = Dash.edge, vertical = Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        step.failure?.let { failure -> item { FailureText(failure) } }
        item {
            PlanTitleField(draft.title, { text -> actions.edit { it.copy(title = text.take(PlanDraft.TITLE_MAX)) } })
        }
        item { DashSectionTitle(stringResource(R.string.planning_plan_exercises)) }
        itemsIndexed(draft.exercises, key = { index, exercise -> "$index-${exercise.exerciseId}" }) { index, exercise ->
            PlanExerciseEditRow(index, exercise, draft.exercises.size, actions::edit)
        }
        item {
            if (draft.exercises.isEmpty()) {
                Text(
                    stringResource(R.string.planning_plan_need_exercise),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (draft.exercises.size < PlanDraft.EXERCISES_MAX) {
                OutlinedButton(
                    onClick = actions::addExercise,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                ) { Text(stringResource(R.string.planning_add_exercise)) }
            }
        }
        item { Timing(draft, today, actions) }
    }
}

/** "Wann": Heute, Datum (from tomorrow, Berlin day), or Jede Woche with the weekday chips. */
@Composable
private fun Timing(
    draft: PlanDraft,
    today: CalendarDate,
    actions: PlanEditorActions,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val tomorrow = LocalDate.parse(today.iso).plusDays(1)
    Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        Text(
            stringResource(R.string.planning_plan_when),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        PlanChoices(PlanTiming.entries, draft.timing, PlanTiming::label) { option ->
            actions.edit {
                // A date starts on tomorrow, so "Datum" can be saved without touching the picker.
                val date = it.date ?: CalendarDate(tomorrow.toString())
                it.copy(timing = option, date = if (option == PlanTiming.Date) date else it.date)
            }
        }
        when (draft.timing) {
            PlanTiming.Today -> Unit
            PlanTiming.Date ->
                draft.date?.let { date ->
                    PlanLink(
                        title = dayTitle(date, currentLocale()),
                        detail = stringResource(R.string.planning_plan_date),
                        onClick = { picking = true },
                    )
                }
            PlanTiming.Weekly -> {
                WeekdayChips(draft.weekdays, { day ->
                    actions.edit { it.copy(weekdays = Weekdays.toggle(it.weekdays, day)) }
                })
                SwitchRow(stringResource(R.string.programs_progressive), draft.progressive) { on ->
                    actions.edit { it.copy(progressive = on) }
                }
                Text(
                    stringResource(R.string.planning_plan_weekly_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (picking) {
        DayPicker(draft.date, tomorrow, { picking = false }) { day -> actions.edit { it.copy(date = day) } }
    }
}

/** Material's date picker from [tomorrow] on, like the iOS `DatePicker(in: Date()...)` of "Datum". */
@OptIn(ExperimentalMaterial3Api::class) // DatePicker is still experimental in Material 3.
@Composable
private fun DayPicker(
    chosen: CalendarDate?,
    tomorrow: LocalDate,
    onClose: () -> Unit,
    onPick: (CalendarDate) -> Unit,
) {
    val first = tomorrow.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    val initial = chosen?.let { LocalDate.parse(it.iso) } ?: tomorrow
    val picker =
        rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            selectableDates =
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= first
                },
        )
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let { millis ->
                    onPick(
                        CalendarDate(
                            Instant
                                .ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .toString(),
                        ),
                    )
                }
                onClose()
            }) { Text(stringResource(R.string.planning_ok)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.programs_cancel)) } },
    ) { DatePicker(picker) }
}

private fun PlanTiming.label(): Int =
    when (this) {
        PlanTiming.Today -> R.string.planning_plan_today
        PlanTiming.Date -> R.string.planning_plan_date
        PlanTiming.Weekly -> R.string.planning_plan_weekly
    }
