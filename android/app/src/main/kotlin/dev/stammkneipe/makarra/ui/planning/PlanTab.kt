package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.programs.programRoutes
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The Plan tab: the week overview with its dates, then plans chronologically with their status, the
 * templates and routines. Planning and program screens live in this graph, so Today and the profile
 * open them here instead of keeping a second copy.
 */
fun planTab(
    deps: PlanningDeps,
    starter: PlanStarter,
    loadExercises: suspend () -> List<Exercise> = { emptyList() },
    loadExercise: suspend (String) -> Exercise? = { null },
): TabContent =
    TabContent(
        start = { nav -> PlanRoot(nav, deps, starter, loadExercise) },
        routes = { nav ->
            planningRoutes(nav, deps, starter, loadExercises, loadExercise)
            programRoutes(nav, deps, loadExercise)
        },
    )

@Composable
private fun PlanRoot(
    nav: NavHostController,
    deps: PlanningDeps,
    starter: PlanStarter,
    loadExercise: suspend (String) -> Exercise?,
) {
    val model =
        viewModel(key = "plan-tab") {
            PlanListViewModel(deps.api, deps.mirror, deps.queue, deps.clock, deps.onUnauthorized)
        }
    val state by model.state.collectAsStateWithLifecycle()
    // Back from an editor: the server's rows replace the list, so a replayed create shows once.
    androidx.compose.runtime.LaunchedEffect(Unit) { model.load() }
    // A coach change or a day change reloads when the tab is shown again.
    ReloadPlansWhenStale(model)
    PlanListScreen(
        state = state,
        actions =
            object : PlanListActions {
                override fun start(plan: Plan) = starter.start(nav, plan)

                override fun skip(plan: Plan) = model.skip(plan.id)

                override fun delete(plan: Plan) = model.delete(plan.id)

                override fun newTemplate() = nav.navigate(PlanningRoute.NEW_TEMPLATE)

                override fun newPlan() = nav.navigate(PlanningRoute.NEW_PLAN)

                override fun editTemplate(template: Template) = nav.navigate(PlanningRoute.template(template.id))

                override fun deleteTemplate(template: Template) = model.deleteTemplate(template)

                override fun pause(
                    template: Template,
                    paused: Boolean,
                ) = model.setPaused(template, paused)

                override fun dismissFailure() = model.dismissFailure()
            },
        loadExercise = loadExercise,
        week = {
            planWeekOverview(
                state,
                onNewPlan = { nav.navigate(PlanningRoute.NEW_PLAN) },
                onStart = { starter.start(nav, it) },
            )
        },
    )
}

/**
 * The current week with its dates: one chip per day, today marked, a selected day with its sessions or
 * "Training planen", and arrows to other weeks. Existing previews over the week change stay below in
 * the full plan list.
 */
@OptIn(ExperimentalMaterial3Api::class) // FilterChip is still experimental in Material 3.
internal fun LazyListScope.planWeekOverview(
    state: PlanListState,
    onNewPlan: () -> Unit,
    onStart: (Plan) -> Unit,
) {
    val today = state.today
    if (today == null) return
    item(key = "week") {
        // Saved as ISO text: CalendarDate is a value class and the Bundle saver does not know it.
        var weekStartIso by rememberSaveable { mutableStateOf(DefaultCalendarRules.isoWeekStart(today).iso) }
        var selectedIso by rememberSaveable { mutableStateOf(today.iso) }
        val weekStart = CalendarDate(weekStartIso)
        val selected = CalendarDate(selectedIso)
        val locale = currentLocale()
        val inWeek = weekStart != DefaultCalendarRules.isoWeekStart(today)
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            DashSectionTitle(stringResource(R.string.plan_week_title))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ weekStartIso = DefaultCalendarRules.addDays(weekStart, -DAYS_PER_WEEK).iso }) {
                    Icon(painterResource(R.drawable.ic_back), stringResource(R.string.plan_week_previous))
                }
                Text(
                    weekRange(weekStart, locale),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (inWeek) {
                    TextButton({ weekStartIso = DefaultCalendarRules.isoWeekStart(today).iso }) {
                        Text(stringResource(R.string.plan_week_current))
                    }
                }
                IconButton({ weekStartIso = DefaultCalendarRules.addDays(weekStart, DAYS_PER_WEEK).iso }) {
                    Icon(painterResource(R.drawable.ic_skip_next), stringResource(R.string.plan_week_next))
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
                items((0 until DAYS_PER_WEEK).map { DefaultCalendarRules.addDays(weekStart, it) }) { day ->
                    FilterChip(
                        selected = day == selected,
                        onClick = { selectedIso = day.iso },
                        label = { Text(dayChip(day, today, locale)) },
                        modifier = Modifier.heightIn(min = Dash.touchTarget),
                    )
                }
            }
            DayCard(state, selected, today, onStart, onNewPlan)
        }
    }
}

@Composable
private fun DayCard(
    state: PlanListState,
    day: CalendarDate,
    today: CalendarDate,
    onStart: (Plan) -> Unit,
    onNewPlan: () -> Unit,
) {
    val plans =
        when (val load = state.plans) {
            is Load.Ready -> load.value.filter { it.plannedOn == day }
            else -> emptyList()
        }
    DashCard {
        Text(dayTitle(day, currentLocale()), style = MaterialTheme.typography.titleMedium)
        if (plans.isEmpty()) {
            Text(
                stringResource(R.string.plan_day_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ProminentButton(onClick = onNewPlan, modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget)) {
                Text(stringResource(R.string.planning_plan_title))
            }
        } else {
            plans.forEachIndexed { index, plan ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PlanSummary(plan)
                Text(
                    statusText(plan.status),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (day == today && plan.status == PlanStatus.Planned) {
                    ProminentButton(
                        onClick = { onStart(plan) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                    ) { Text(stringResource(R.string.planning_start)) }
                }
            }
        }
    }
}

@Composable
private fun dayChip(
    day: CalendarDate,
    today: CalendarDate,
    locale: Locale,
): String {
    val date = LocalDate.parse(day.iso)
    val name = date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, locale)
    val suffix = if (day == today) " · ${stringResource(R.string.plan_week_today)}" else ""
    return "$name ${date.dayOfMonth}$suffix"
}

private fun weekRange(
    start: CalendarDate,
    locale: Locale,
): String {
    val from = LocalDate.parse(start.iso)
    val format = DateTimeFormatter.ofPattern("d. MMM", locale)
    return "${from.format(format)} – ${from.plusDays(LAST_DAY.toLong()).format(format)}"
}

private const val DAYS_PER_WEEK = 7
private const val LAST_DAY = DAYS_PER_WEEK - 1
