package dev.stammkneipe.makarra.ui.training

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ProgramRunPatch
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
import dev.stammkneipe.makarra.ui.planning.PlanningActions
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.PlanningRoute
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle
import dev.stammkneipe.makarra.ui.programs.ProgramListState
import dev.stammkneipe.makarra.ui.programs.ProgramListViewModel
import dev.stammkneipe.makarra.ui.programs.ProgramRoute
import dev.stammkneipe.makarra.ui.programs.ProgramSection
import dev.stammkneipe.makarra.ui.programs.ProgramSectionActions
import dev.stammkneipe.makarra.ui.programs.RepeatForm
import dev.stammkneipe.makarra.ui.stats.KraftStatsState
import dev.stammkneipe.makarra.ui.stats.KraftStatsViewModel
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.stats.StatsRoute
import dev.stammkneipe.makarra.ui.stats.kraftWeekSection
import dev.stammkneipe.makarra.ui.stats.statsSections
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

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
    val run = models.programs.run
    val todayFirst = KraftLayout.todayFirst(todayPlans, run)
    val program = programSection(models.programs, models.programActions(nav, starter, currentLocale()))
    val day = TodayView(plansState.plans, todayPlans, run, todayFirst)

    // iOS KraftView: the program goes first only when its next session is the way in today.
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dash.edge),
        verticalArrangement = Arrangement.spacedBy(Dash.section),
    ) {
        item {
            dev.stammkneipe.makarra.ui.ai
                .AiEntry()
        }
        if (plansState.offline) {
            item { DashMuted(stringResource(R.string.planning_offline_list)) }
        }
        if (!todayFirst) program()
        todaySection(day, starter, nav, starts, info::show)
        stats?.let { kraftWeekSection(models.stats) }
        if (todayFirst) program()
        upcomingSection(plansState, nav)
        planningSection(nav, todayPlans.isNotEmpty(), starts)
        stats?.let { statsSections(models.stats) { nav.navigate(StatsRoute.exercise(it.exerciseId)) } }
    }
    ExerciseInfoHost(info)
}

/** The "Heute" section's inputs: the load, today's open plans, the run for the program line, and the order. */
private class TodayView(
    val plans: Load<List<Plan>>,
    val open: List<Plan>,
    val run: ProgramRun?,
    val todayFirst: Boolean,
)

private class KraftModels(
    val plans: PlanListState,
    val stats: KraftStatsState,
    val programs: ProgramListState,
    val programModel: ProgramListViewModel?,
) {
    fun programActions(
        nav: NavHostController,
        starter: PlanStarter?,
        locale: Locale,
    ): ProgramSectionActions? {
        val model = programModel ?: return null
        return object : ProgramSectionActions {
            override fun choose() = nav.navigate(ProgramRoute.LIST)

            override fun startNext() = model.todaysWorkout { plan -> starter?.start(nav, plan) }

            override fun update(patch: ProgramRunPatch) = model.update(patch)

            override fun openProgram(id: String) = nav.navigate(ProgramRoute.detail(id))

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
    plansModel?.let { ReloadWhenStale(it) }
    LaunchedEffect(statsModel) { statsModel?.load() }
    LaunchedEffect(programModel) { programModel?.load() }
    return KraftModels(plansState, statsState, programState, programModel)
}

/**
 * The app may stay open or in the background over midnight, and the coach or MCP may add plans meanwhile.
 * Reloads on resume and on a date, time, or zone change while shown, only when [PlanListViewModel.plansStale].
 */
@Composable
private fun ReloadWhenStale(model: PlanListViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    DisposableEffect(model, context, lifecycleOwner) {
        val reload = { if (model.plansStale()) scope.launch { model.load() } }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) reload() }
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    // In the background the next ON_RESUME checks again; no load while not shown.
                    if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) reload()
                }
            }
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            context.unregisterReceiver(receiver)
        }
    }
}

private fun todayOpenPlans(state: PlanListState): List<Plan> =
    when (val plans = state.plans) {
        is Load.Ready ->
            plans.value.filter { it.plannedOn == state.today && it.status == PlanStatus.Planned }
        else -> emptyList()
    }

/**
 * iOS `PlanningSections`: "Training planen" and "Ohne Plan starten" while today has plans (the empty day
 * shows them itself), then the way to plans, templates, and routines, and the muscle builder.
 */
private fun LazyListScope.planningSection(
    nav: NavHostController,
    hasTodayPlans: Boolean,
    starts: KraftStarts,
) {
    if (hasTodayPlans) {
        item { PlanningActions({ nav.navigate(PlanningRoute.NEW_PLAN) }, starts.startFree, todayFirst = false) }
    }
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
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        ) { Text(stringResource(R.string.session_builder_open)) }
    }
}

private fun LazyListScope.todaySection(
    day: TodayView,
    starter: PlanStarter?,
    nav: NavHostController,
    starts: KraftStarts,
    onInfo: (String) -> Unit,
) {
    item {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            DashSectionTitle(stringResource(R.string.kraft_today_section))
            when (val plans = day.plans) {
                Load.Loading ->
                    DashCard {
                        Box(Modifier.fillMaxWidth().padding(Dash.pad), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                is Load.Failed -> DashCard { FailureText(plans.failure) }
                is Load.Ready ->
                    if (day.open.isEmpty()) {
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
                            PlanningActions({ nav.navigate(PlanningRoute.NEW_PLAN) }, starts.startFree, day.todayFirst)
                        }
                    } else {
                        day.open.forEach { plan ->
                            TodayPlanCard(plan, programLine(plan, day.run), onInfo) { starter?.start(nav, plan) }
                        }
                    }
            }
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
    onStart: () -> Unit,
) {
    DashCard {
        PlanSummary(plan)
        val line = programLine ?: plan.notes?.takeIf { it.isNotBlank() }
        line?.let { text ->
            Text(
                text,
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

/** The "Trainingsplan" section as one item, placed by [KraftLayout.todayFirst]. Nothing without deps. */
private fun programSection(
    state: ProgramListState,
    actions: ProgramSectionActions?,
): LazyListScope.() -> Unit =
    {
        if (actions != null && state.runLoaded) {
            item(key = "program") { ProgramSection(state, actions) }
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
