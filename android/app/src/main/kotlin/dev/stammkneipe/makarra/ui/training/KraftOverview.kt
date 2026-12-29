package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ProgramRunPatch
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashNavRow
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.LocalTabOpen
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.exercises.ExerciseInfoHost
import dev.stammkneipe.makarra.ui.exercises.rememberExerciseInfoController
import dev.stammkneipe.makarra.ui.planning.EndurancePlanCard
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanExerciseRows
import dev.stammkneipe.makarra.ui.planning.PlanListState
import dev.stammkneipe.makarra.ui.planning.PlanListViewModel
import dev.stammkneipe.makarra.ui.planning.PlanStarter
import dev.stammkneipe.makarra.ui.planning.PlanSummary
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.PlanningRoute
import dev.stammkneipe.makarra.ui.planning.ReloadPlansWhenStale
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.programs.ProgramListState
import dev.stammkneipe.makarra.ui.programs.ProgramListViewModel
import dev.stammkneipe.makarra.ui.programs.ProgramRoute
import dev.stammkneipe.makarra.ui.programs.ProgramSection
import dev.stammkneipe.makarra.ui.programs.ProgramSectionActions
import dev.stammkneipe.makarra.ui.programs.RepeatForm
import dev.stammkneipe.makarra.ui.stats.KraftStatsState
import dev.stammkneipe.makarra.ui.stats.KraftStatsViewModel
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.stats.kraftWeekSection
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale

/**
 * Heute: the running workout has priority (KraftScreen shows it), otherwise today's plans, the two
 * spontaneous starts, and the week. Planning, programs and detail stats are one tap away in their tabs.
 */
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
    val run = models.programs.run
    val todayFirst = KraftLayout.todayFirst(todayPlans, run)
    val openTab = LocalTabOpen.current
    val program = programSection(models.programs, models.programActions(nav, openTab, starter, currentLocale()))
    val endurancePlans = (plansState.endurancePlans as? Load.Ready)?.value.orEmpty()
    val enduranceToday = endurancePlans.filter { plan -> plansState.today == plan.plannedOn }
    val day = TodayView(plansState.plans, todayPlans, run, todayFirst, enduranceToday)

    // iOS KraftView: the program goes first only when its next session is the way in today.
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dash.edge),
        verticalArrangement = Arrangement.spacedBy(Dash.section),
    ) {
        if (!todayFirst) program()
        todaySection(day, starter, openTab, nav, info::show)
        item { SpontaneousSection(starts) }
        stats?.let {
            kraftWeekSection(models.stats)
            item {
                DashNavRow(stringResource(R.string.today_all_stats)) {
                    openTab(AppDestination.Progress, null)
                }
            }
        }
        if (todayFirst) program()
    }
    ExerciseInfoHost(info)
}

/** The "Heute" section's inputs: the load, today's open plans, the run for the program line, and the order. */
private class TodayView(
    val plans: Load<List<Plan>>,
    val open: List<Plan>,
    val run: ProgramRun?,
    val todayFirst: Boolean,
    val endurance: List<EndurancePlan>,
)

private class KraftModels(
    val plans: PlanListState,
    val stats: KraftStatsState,
    val programs: ProgramListState,
    val programModel: ProgramListViewModel?,
) {
    fun programActions(
        nav: NavHostController,
        openTab: (AppDestination, String?) -> Unit,
        starter: PlanStarter?,
        locale: Locale,
    ): ProgramSectionActions? {
        val model = programModel ?: return null
        return object : ProgramSectionActions {
            override fun choose() = openTab(AppDestination.Plan, ProgramRoute.LIST)

            override fun startNext() = model.todaysWorkout { plan -> starter?.start(nav, plan) }

            override fun update(patch: ProgramRunPatch) = model.update(patch)

            override fun openProgram(id: String) = openTab(AppDestination.Plan, ProgramRoute.detail(id))

            override fun repeat() = model.openRepeat(locale)

            override fun editRepeat(change: (RepeatForm) -> RepeatForm) = model.editRepeat(change)

            override fun sendRepeat() = model.sendRepeat()

            override fun confirmRepeatReplace() = model.confirmRepeatReplace()

            override fun closeRepeat() = model.closeRepeat()

            override fun dismissFailure() = model.dismissFailure()
        }
    }
}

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
    plansModel?.let { ReloadPlansWhenStale(it) }
    LaunchedEffect(statsModel) { statsModel?.load() }
    LaunchedEffect(programModel) { programModel?.load() }
    return KraftModels(plansState, statsState, programState, programModel)
}

private fun todayOpenPlans(state: PlanListState): List<Plan> =
    when (val plans = state.plans) {
        is Load.Ready ->
            plans.value.filter { it.plannedOn == state.today && it.status == PlanStatus.Planned }
        else -> emptyList()
    }

private fun LazyListScope.todaySection(
    day: TodayView,
    starter: PlanStarter?,
    openTab: (AppDestination, String?) -> Unit,
    nav: NavHostController,
    onInfo: (String) -> Unit,
) {
    item {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.section)) {
            // No "Heute" title here: the top bar of the screen already says it.
            when (val plans = day.plans) {
                Load.Loading -> TodayPlanSkeleton()
                is Load.Failed -> DashCard { FailureText(plans.failure) }
                is Load.Ready ->
                    if (day.open.isEmpty() && day.endurance.isEmpty()) {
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
                                onClick = { openTab(AppDestination.Plan, PlanningRoute.NEW_PLAN) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                            ) { Text(stringResource(R.string.planning_plan_title)) }
                        }
                    } else {
                        day.open.forEach { plan ->
                            TodayPlanCard(
                                plan = plan,
                                programLine = programLine(plan, day.run),
                                onInfo = onInfo,
                                onOpenPlan = { openTab(AppDestination.Plan, null) },
                            ) { starter?.start(nav, plan) }
                        }
                    }
            }
            day.endurance.forEach { plan -> EndurancePlanCard(plan) }
        }
    }
}

/** iOS `Plan.programLine`: "Einheit 4 von 24" with the loaded run, "Trainingsplan" without it. */
@Composable
private fun programLine(
    plan: Plan,
    run: ProgramRun?,
): String? {
    val session = plan.programSession ?: return null
    return if (run != null && run.id == plan.programRunId) {
        stringResource(R.string.programs_session, session, run.sessionsTotal)
    } else {
        stringResource(R.string.programs_section)
    }
}

@Composable
private fun TodayPlanCard(
    plan: Plan,
    programLine: String?,
    onInfo: (String) -> Unit,
    onOpenPlan: () -> Unit,
    onStart: () -> Unit,
) {
    JournalPanel {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Dash.row),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_tab_kraft),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(R.string.destination_kraft),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                PlanSummary(plan, featured = true)
            }
            if (LocalDensity.current.fontScale < STACK_PLAN_TEXT) {
                Image(
                    painterResource(R.drawable.share_plate_mark),
                    contentDescription = null,
                    modifier = Modifier.size(76.dp),
                )
            }
        }
        val line = programLine ?: plan.notes?.takeIf { it.isNotBlank() }
        line?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        PlanActions(onStart, onOpenPlan)
        if (plan.exercises.isNotEmpty()) {
            PlanExerciseRows(plan, onInfo)
        }
    }
}

private const val STACK_PLAN_TEXT = 1.4f

@Composable
private fun PlanActions(
    onStart: () -> Unit,
    onOpenPlan: () -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        ProminentButton(
            onClick = onStart,
            modifier = Modifier.widthIn(min = 156.dp).heightIn(min = Dash.largeTarget),
        ) {
            Icon(painterResource(R.drawable.ic_play), contentDescription = null)
            Text(
                stringResource(R.string.planning_start),
                modifier = Modifier.padding(start = Dash.row),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        TextButton(onClick = onOpenPlan, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
            Text(stringResource(R.string.plan_open), color = MaterialTheme.colorScheme.onSurface)
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** The "Trainingsplan" section as one item, placed by [KraftLayout.todayFirst]. Nothing without deps. */
private fun programSection(
    state: ProgramListState,
    actions: ProgramSectionActions?,
): LazyListScope.() -> Unit =
    {
        if (actions != null) {
            if (state.runLoaded) {
                item(key = "program") { ProgramSection(state, actions) }
            } else {
                item(key = "program-skeleton") { ProgramSectionSkeleton() }
            }
        }
    }
