package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import dev.stammkneipe.makarra.R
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
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanListState
import dev.stammkneipe.makarra.ui.planning.PlanListViewModel
import dev.stammkneipe.makarra.ui.planning.PlanStarter
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.PlanningRoute
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle
import dev.stammkneipe.makarra.ui.planning.exerciseCountOrNull
import dev.stammkneipe.makarra.ui.planning.statusText
import dev.stammkneipe.makarra.ui.programs.ProgramListState
import dev.stammkneipe.makarra.ui.programs.ProgramListViewModel
import dev.stammkneipe.makarra.ui.programs.ProgramRoute
import dev.stammkneipe.makarra.ui.stats.KraftStatsState
import dev.stammkneipe.makarra.ui.stats.KraftStatsViewModel
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.stats.StatsRoute
import dev.stammkneipe.makarra.ui.stats.statsSections
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The Kraft start dashboard, in the iOS `PlanOverview` order: Today first when it is empty and no
 * program run is active, then the stats (week ring, bars, muscles, progression), the program, Today
 * otherwise, upcoming plans, and the way into plans/templates. All values come from the existing
 * ViewModels; nothing is invented here.
 */
@Composable
fun KraftOverview(
    nav: NavHostController,
    planning: PlanningDeps?,
    stats: StatsDeps?,
    starter: PlanStarter?,
    onStartFree: () -> Unit,
) {
    val models = kraftModels(planning, stats)
    val plansState = models.plans
    val todayPlans = todayOpenPlans(plansState)
    val todayFirst = todayPlans.isEmpty() && models.programs.run?.status != ProgramRunStatus.Active

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dash.edge),
        verticalArrangement = Arrangement.spacedBy(Dash.section),
    ) {
        if (plansState.offline) {
            item { DashMuted(stringResource(R.string.planning_offline_list)) }
        }
        if (todayFirst) {
            todaySection(plansState.plans, todayPlans, starter, nav, onStartFree)
        }
        stats?.let { statsSections(models.stats) { nav.navigate(StatsRoute.exercise(it.exerciseId)) } }
        programSection(models.programs.run?.title, models.programs.run?.status, nav)
        if (!todayFirst) {
            todaySection(plansState.plans, todayPlans, starter, nav, onStartFree)
        }
        upcomingSection(plansState, nav)
        planningSection(nav, todayPlans.isNotEmpty(), onStartFree)
    }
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
    onStartFree: () -> Unit,
) {
    item {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            DashSectionTitle(stringResource(R.string.planning_title))
            DashCard {
                DashNavRow(stringResource(R.string.planning_title)) { nav.navigate(PlanningRoute.LIST) }
            }
        }
    }
    if (hasTodayPlans) {
        item {
            ProminentButton(
                onClick = onStartFree,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(R.string.training_start)) }
        }
    }
}

private fun LazyListScope.todaySection(
    plans: Load<List<Plan>>,
    todayPlans: List<Plan>,
    starter: PlanStarter?,
    nav: NavHostController,
    onStartFree: () -> Unit,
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
                            Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
                                ProminentButton(
                                    onClick = onStartFree,
                                    modifier = Modifier.weight(1f).heightIn(min = Dash.touchTarget),
                                ) { Text(stringResource(R.string.training_start)) }
                                OutlinedButton(
                                    onClick = { nav.navigate(PlanningRoute.LIST) },
                                    modifier = Modifier.weight(1f).heightIn(min = Dash.touchTarget),
                                ) { Text(stringResource(R.string.planning_title)) }
                            }
                        }
                    } else {
                        todayPlans.forEach { plan -> TodayPlanCard(plan) { starter?.start(nav, plan) } }
                    }
            }
        }
    }
}

@Composable
private fun TodayPlanCard(
    plan: Plan,
    onStart: () -> Unit,
) {
    DashCard {
        Text(plan.title, style = MaterialTheme.typography.titleMedium)
        val count = plan.exerciseCountOrNull()
        val status = statusText(plan.status)
        Text(
            if (count == null) status else stringResource(R.string.planning_exercise_count, count) + " · " + status,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        plan.notes?.takeIf { it.isNotBlank() }?.let { notes ->
            Text(
                notes,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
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
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            DashSectionTitle(stringResource(R.string.programs_title))
            DashCard {
                val supporting =
                    if (runStatus == ProgramRunStatus.Active && runTitle != null) {
                        runTitle
                    } else {
                        null
                    }
                DashNavRow(stringResource(R.string.programs_title), supporting) {
                    nav.navigate(ProgramRoute.LIST)
                }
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
