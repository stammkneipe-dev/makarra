package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.JournalHeader
import dev.stammkneipe.makarra.ui.LocalProfileAccess
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.ExerciseInfoHost
import dev.stammkneipe.makarra.ui.exercises.rememberExerciseInfoController

/**
 * #160: today through six days, then the templates and routines. Only today's open plans can be started;
 * a program plan (`program_run_id`) is listed and started like any other.
 */
@Suppress("LongParameterList") // The list, its actions, and the optional week header and day filter.
@Composable
fun PlanListScreen(
    state: PlanListState,
    actions: PlanListActions,
    onBack: (() -> Unit)? = null,
    loadExercise: suspend (String) -> Exercise? = { null },
    week: (LazyListScope.() -> Unit)? = null,
    selectedDay: CalendarDate? = null,
    header: (LazyListScope.() -> Unit)? = null,
    flags: PlanListFlags = PlanListFlags(),
) {
    val info = rememberExerciseInfoController(loadExercise)
    Scaffold(
        topBar = {
            if (onBack == null) {
                JournalHeader(stringResource(R.string.destination_plan))
            } else {
                PlanEditorBar(stringResource(R.string.destination_plan), { BackButton(onBack) }) {
                    LocalProfileAccess.current?.invoke()
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = Dash.edge,
                    top = Dash.pad,
                    end = Dash.edge,
                    bottom = Dash.largeTarget + Dash.section,
                ),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            state.failure?.let { failure -> item { FailureRow(failure, actions::dismissFailure) } }
            if (state.offline) item { Muted(R.string.planning_offline_list) }
            header?.invoke(this)
            week?.invoke(this)
            plans(state, actions, info::show, flags)
            endurancePlans(state, flags)
            item {
                ProminentButton(
                    onClick = { actions.newPlan(selectedDay) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                ) { Text(stringResource(R.string.planning_plan_title)) }
            }
            templates(state.templates, actions)
        }
    }
    ExerciseInfoHost(info)
}

private fun LazyListScope.plans(
    state: PlanListState,
    actions: PlanListActions,
    onInfo: (String) -> Unit,
    flags: PlanListFlags,
) {
    item {
        // Neutral on purpose: the displayed week may not be the current one, and a selected
        // day's date is already the first line of its card.
        DashSectionTitle(stringResource(R.string.plan_week_title))
    }
    when (val plans = state.plans) {
        Load.Loading -> item { PlanListSkeleton() }
        is Load.Failed -> item { FailureText(plans.failure) }
        is Load.Ready -> {
            val shown = flags.selectedDay?.let { day -> plans.value.filter { it.plannedOn == day } } ?: plans.value
            // An endurance unit on the same days is still a planned day, so the empty text waits.
            if (shown.isEmpty() && enduranceShown(state, flags).isEmpty()) {
                item {
                    Muted(
                        when {
                            flags.selectedDay != null -> R.string.plan_day_empty
                            flags.autoPlans -> R.string.plan_auto_window
                            else -> R.string.planning_no_plans
                        },
                    )
                }
            } else {
                items(shown, key = { "plan-${it.id}" }) { plan ->
                    val startable = plan.plannedOn == state.today && plan.status == PlanStatus.Planned
                    PlanCard(plan, startable, actions, onInfo, flags.unitActions)
                }
            }
        }
    }
}

private fun LazyListScope.templates(
    templates: Load<List<Template>>,
    actions: PlanListActions,
) {
    item {
        FlowRow(
            Modifier.fillMaxWidth().padding(top = Dash.gap),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            DashSectionTitle(stringResource(R.string.planning_templates))
            // Inline and labelled: the old floating + overlapped the list and read like workout planning.
            TextButton(onClick = actions::newTemplate, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.planning_template_new), Modifier.padding(start = Dash.unit))
            }
        }
    }
    when (templates) {
        Load.Loading -> item { PlanTemplateSkeleton() }
        is Load.Failed -> item { FailureText(templates.failure) }
        is Load.Ready ->
            if (templates.value.isEmpty()) {
                item { Muted(R.string.planning_no_templates) }
            } else {
                items(templates.value, key = { "template-${it.id}" }) { template -> TemplateRow(template, actions) }
            }
    }
}

@Composable
private fun PlanCard(
    plan: Plan,
    startable: Boolean,
    actions: PlanListActions,
    onInfo: (String) -> Unit,
    unitActions: UnitActions,
) {
    DashCard {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val colors = MaterialTheme.colorScheme
            Text(
                dayTitle(plan.plannedOn, currentLocale()),
                style = MaterialTheme.typography.labelLarge,
                color = if (startable) colors.primary else colors.onSurfaceVariant,
            )
            PlanOriginLine(plan)
        }
        PlanSummary(plan)
        PlanExerciseRows(plan, onInfo)
        if (startable) {
            ProminentButton(
                onClick = { actions.start(plan) },
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(R.string.planning_start)) }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (plan.status == PlanStatus.Planned) {
                if (unitActions.edit && plan.startedAt == null) {
                    TextButton(onClick = { actions.edit(plan) }, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                        Text(stringResource(R.string.plan_edit))
                    }
                }
                if (unitActions.move && plan.startedAt == null) {
                    TextButton(onClick = { actions.move(plan) }, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                        Text(stringResource(R.string.plan_move))
                    }
                }
                TextButton(onClick = { actions.skip(plan) }, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                    Text(stringResource(R.string.planning_skip))
                }
            }
            TextButton(onClick = { actions.delete(plan) }, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                Text(stringResource(R.string.planning_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** "Programm · Einheit 4" or "Einzeltermin": the row says what it belongs to, next to its date. */
@Composable
internal fun PlanOriginLine(plan: Plan) {
    val origin = UnitOrigin.of(plan)
    val text =
        when (origin) {
            UnitOrigin.Single -> stringResource(R.string.plan_origin_single)
            is UnitOrigin.Program ->
                if (origin.session == null) {
                    stringResource(R.string.plan_origin_program)
                } else {
                    stringResource(R.string.plan_origin_program_session, origin.session)
                }
            is UnitOrigin.Routine -> stringResource(R.string.plan_origin_routine)
        }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun PlanSummary(
    plan: Plan,
    featured: Boolean = false,
) {
    if (featured) {
        Text(plan.title, style = MaterialTheme.typography.headlineMedium)
    } else {
        PlanHeading(plan.title)
    }
    plan.createdByName?.let { Text(stringResource(R.string.planning_author, it)) }
    val count = plan.exerciseCountOrNull()
    val status = statusText(plan.status)
    Text(
        if (count == null) status else stringResource(R.string.planning_exercise_count, count) + " · " + status,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun statusText(status: PlanStatus): String =
    stringResource(
        when (status) {
            PlanStatus.Planned -> R.string.planning_status_planned
            PlanStatus.Done -> R.string.planning_status_done
            PlanStatus.Skipped -> R.string.planning_status_skipped
        },
    )

@Composable
private fun Muted(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun FailureRow(
    failure: ApiFailure,
    onDismiss: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { FailureText(failure) }
        TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.planning_ok))
        }
    }
}
