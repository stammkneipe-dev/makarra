package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.ProgramRunStatus
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashMuted
import dev.stammkneipe.makarra.ui.DashNavRow
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.ExerciseInfoHost
import dev.stammkneipe.makarra.ui.exercises.rememberExerciseInfoController
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanExerciseRows
import dev.stammkneipe.makarra.ui.planning.PlanListState
import dev.stammkneipe.makarra.ui.planning.PlanListViewModel
import dev.stammkneipe.makarra.ui.planning.PlanStarter
import dev.stammkneipe.makarra.ui.planning.PlanSummary
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.PlanningRoute
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle
import dev.stammkneipe.makarra.ui.programs.ProgramListState
import dev.stammkneipe.makarra.ui.programs.ProgramListViewModel
import dev.stammkneipe.makarra.ui.programs.ProgramRoute
import dev.stammkneipe.makarra.ui.stats.KraftStatsState
import dev.stammkneipe.makarra.ui.stats.KraftStatsViewModel
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.stats.StatsRoute
import dev.stammkneipe.makarra.ui.stats.statsSections
import kotlinx.coroutines.flow.MutableStateFlow

/** Keep workout starts and planning above the variable-length exercise history. */
@Suppress("LongParameterList") // Overview deps plus the exercise info loader.
@Composable
fun KraftOverview(
    nav: NavHostController,
    planning: PlanningDeps?,
    stats: StatsDeps?,
    starter: PlanStarter?,
    starts: KraftStarts,
    loadExercise: suspend (String) -> Exercise? = { null },
) {
    val models = kraftModels(planning, stats)
    val plansState = models.plans
    val todayPlans = todayOpenPlans(plansState)
    val info = rememberExerciseInfoController(loadExercise)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dash.edge),
        verticalArrangement = Arrangement.spacedBy(Dash.section),
    ) {
        if (plansState.offline) {
            item { DashMuted(stringResource(R.string.planning_offline_list)) }
        }
        todaySection(plansState.plans, todayPlans, starter, nav, starts, info::show)
        programSection(models.programs.run?.title, models.programs.run?.status, nav)
        upcomingSection(plansState, nav)
        // The loaded empty day already offers all three actions.
        if (todayPlans.isNotEmpty() || plansState.plans !is Load.Ready) {
            planningSection(nav, todayPlans.isNotEmpty(), starts)
        }
        stats?.let { statsSections(models.stats) { nav.navigate(StatsRoute.exercise(it.exerciseId)) } }
    }
    ExerciseInfoHost(info)
}

private class KraftModels(
    val plans: PlanListState,
    val stats: KraftStatsState,
    val programs: ProgramListState,
)

/** The overview's three ViewModels and their loads; absent deps give empty states. */
@Composable
private fun kraftModels(
    planning: PlanningDeps?,
    stats: StatsDeps?,
): KraftModels {
    val plansModel =
        planning?.let {
            viewModel(key = "kraft-plans") {
                PlanListViewModel(it.api, it.mirror, it.queue, it.clock, it.onUnauthorized)
            }
        }
    val emptyPlans = remember { MutableStateFlow(PlanListState()) }
    val plansState by (plansModel?.state ?: emptyPlans).collectAsStateWithLifecycle()
    val statsModel =
        stats?.let {
            viewModel(key = "kraft-stats") {
                KraftStatsViewModel(it.api, it.onUnauthorized, it.onWeeks, it.widgets)
            }
        }
    val emptyStats = remember { MutableStateFlow(KraftStatsState()) }
    val statsState by (statsModel?.state ?: emptyStats).collectAsStateWithLifecycle()
    val programModel =
        planning?.let {
            viewModel(key = "kraft-program") { ProgramListViewModel(it.api, it.locale, it.onUnauthorized) }
        }
    val emptyPrograms = remember { MutableStateFlow(ProgramListState()) }
    val programState by (programModel?.state ?: emptyPrograms).collectAsStateWithLifecycle()
    LaunchedEffect(plansModel) { plansModel?.load() }
    LaunchedEffect(statsModel) { statsModel?.load() }
    LaunchedEffect(programModel) { programModel?.load() }
    return KraftModels(plansState, statsState, programState)
}

private fun todayOpenPlans(state: PlanListState): List<Plan> =
    when (val plans = state.plans) {
        is Load.Ready ->
            plans.value.filter { it.plannedOn == state.today && it.status == PlanStatus.Planned }
        else -> emptyList()
    }

private fun LazyListScope.planningSection(
    nav: NavHostController,
    hasTodayPlans: Boolean,
    starts: KraftStarts,
) {
    item {
        DashCard {
            DashNavRow(stringResource(R.string.planning_title), modifier = Modifier.semantics { heading() }) {
                nav.navigate(PlanningRoute.LIST)
            }
        }
    }
    item {
        OutlinedButton(
            onClick = starts.openBuilder,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        ) { Text(stringResource(R.string.session_builder_open)) }
    }
    if (hasTodayPlans) {
        item {
            OutlinedButton(
                onClick = starts.startFree,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(R.string.training_free_title)) }
        }
    }
}

@Suppress("LongParameterList") // Section state plus info callback, like the card it builds.
private fun LazyListScope.todaySection(
    plans: Load<List<Plan>>,
    todayPlans: List<Plan>,
    starter: PlanStarter?,
    nav: NavHostController,
    starts: KraftStarts,
    onInfo: (String) -> Unit,
) {
    item {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            DashSectionTitle(stringResource(R.string.kraft_today_section))
            when (plans) {
                Load.Loading ->
                    DashCard {
                        Box(Modifier.fillMaxWidth().padding(Dash.pad), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                is Load.Failed -> DashCard { FailureText(plans.failure) }
                is Load.Ready ->
                    if (todayPlans.isEmpty()) {
                        DashCard {
                            Text(
                                stringResource(R.string.kraft_today_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                stringResource(R.string.kraft_today_empty_text),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            ProminentButton(
                                onClick = starts.startFree,
                                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                            ) { Text(stringResource(R.string.training_start)) }
                            OutlinedButton(
                                onClick = { nav.navigate(PlanningRoute.LIST) },
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                            ) { Text(stringResource(R.string.planning_title)) }
                            OutlinedButton(
                                onClick = starts.openBuilder,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                            ) { Text(stringResource(R.string.session_builder_open)) }
                        }
                    } else {
                        todayPlans.forEach { plan -> TodayPlanCard(plan, onInfo) { starter?.start(nav, plan) } }
                    }
            }
        }
    }
}

@Composable
private fun TodayPlanCard(
    plan: Plan,
    onInfo: (String) -> Unit,
    onStart: () -> Unit,
) {
    DashCard {
        PlanSummary(plan)
        plan.notes?.takeIf { it.isNotBlank() }?.let { notes ->
            Text(
                notes,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PlanExerciseRows(plan, onInfo)
        ProminentButton(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        ) { Text(stringResource(R.string.planning_start)) }
    }
}

private fun LazyListScope.programSection(
    runTitle: String?,
    runStatus: ProgramRunStatus?,
    nav: NavHostController,
) {
    item {
        DashCard {
            val supporting = runTitle?.takeIf { runStatus == ProgramRunStatus.Active }
            DashNavRow(stringResource(R.string.programs_title), supporting, Modifier.semantics { heading() }) {
                nav.navigate(ProgramRoute.LIST)
            }
        }
    }
}

private fun LazyListScope.upcomingSection(
    state: PlanListState,
    nav: NavHostController,
) {
    val upcoming =
        when (val plans = state.plans) {
            is Load.Ready ->
                plans.value.filter {
                    state.today != null && it.plannedOn.iso > state.today.iso && it.status == PlanStatus.Planned
                }
            else -> emptyList()
        }
    if (upcoming.isEmpty()) return
    item {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            DashSectionTitle(stringResource(R.string.kraft_upcoming_title))
            DashCard {
                upcoming.forEachIndexed { index, plan ->
                    if (index > 0) HorizontalDivider(color = dashColors().hairline)
                    val locale = currentLocale()
                    DashNavRow(
                        title = plan.title,
                        supporting = dayTitle(plan.plannedOn, locale),
                    ) { nav.navigate(PlanningRoute.LIST) }
                }
            }
        }
    }
}
