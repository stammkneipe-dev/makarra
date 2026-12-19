package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.ExerciseInfoHost
import dev.stammkneipe.makarra.ui.exercises.rememberExerciseInfoController

/**
 * #160: today through six days, then the templates and routines. Only today's open plans can be started;
 * a program plan (`program_run_id`) is listed and started like any other.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun PlanListScreen(
    state: PlanListState,
    actions: PlanListActions,
    onBack: () -> Unit,
    loadExercise: suspend (String) -> Exercise? = { null },
) {
    val info = rememberExerciseInfoController(loadExercise)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.planning_title)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = actions::newTemplate) {
                Icon(
                    painterResource(R.drawable.ic_add),
                    contentDescription = stringResource(R.string.planning_template_new),
                )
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
            item {
                ProminentButton(
                    onClick = actions::newPlan,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                ) { Text(stringResource(R.string.planning_plan_title)) }
            }
            plans(state, actions, info::show)
            templates(state.templates, actions)
        }
    }
    ExerciseInfoHost(info)
}

private fun LazyListScope.plans(
    state: PlanListState,
    actions: PlanListActions,
    onInfo: (String) -> Unit,
) {
    item { DashSectionTitle(stringResource(R.string.planning_week)) }
    when (val plans = state.plans) {
        Load.Loading -> item { Spinner() }
        is Load.Failed -> item { FailureText(plans.failure) }
        is Load.Ready ->
            if (plans.value.isEmpty()) {
                item { Muted(R.string.planning_no_plans) }
            } else {
                items(plans.value, key = { "plan-${it.id}" }) { plan ->
                    val startable = plan.plannedOn == state.today && plan.status == PlanStatus.Planned
                    PlanCard(plan, startable, actions, onInfo)
                }
            }
    }
}

private fun LazyListScope.templates(
    templates: Load<List<Template>>,
    actions: PlanListActions,
) {
    item {
        Box(Modifier.padding(top = Dash.gap)) {
            DashSectionTitle(stringResource(R.string.planning_templates))
        }
    }
    when (templates) {
        Load.Loading -> item { Spinner() }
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
) {
    DashCard {
        Text(
            dayTitle(plan.plannedOn, currentLocale()),
            style = MaterialTheme.typography.labelLarge,
            color = if (startable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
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

@Composable
internal fun PlanSummary(plan: Plan) {
    Text(plan.title, style = MaterialTheme.typography.titleLarge)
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
private fun TemplateRow(
    template: Template,
    actions: PlanListActions,
) {
    val locale = currentLocale()
    val days = template.weekdays.filter(Weekdays::isValid).joinToString(", ") { weekdayShort(it, locale) }
    ListItem(
        headlineContent = { Text(template.title, style = MaterialTheme.typography.titleMedium) },
        supportingContent = {
            Text(if (days.isEmpty()) stringResource(R.string.planning_template_no_days) else days)
        },
        trailingContent =
            if (template.weekdays.isEmpty()) {
                null
            } else {
                {
                    val label = stringResource(R.string.planning_routine_active, template.title)
                    Switch(
                        checked = !template.paused,
                        onCheckedChange = { active -> actions.pause(template, !active) },
                        modifier = Modifier.semantics { this.contentDescription = label },
                    )
                }
            },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = Dash.touchTarget)
                .clip(MaterialTheme.shapes.large)
                .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), MaterialTheme.shapes.large)
                .clickable(role = Role.Button) { actions.editTemplate(template) },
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
private fun Spinner() {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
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
