package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.programs.programRoutes
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private const val DAYS_PER_WEEK = 7
private const val LAST_DAY = DAYS_PER_WEEK - 1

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
    val today = state.today ?: DefaultCalendarRules.berlinToday(deps.clock())
    // Saved as ISO text: CalendarDate is a value class and the Bundle saver does not know it.
    var weekStartIso by rememberSaveable { mutableStateOf(DefaultCalendarRules.isoWeekStart(today).iso) }
    var selectedIso by rememberSaveable { mutableStateOf<String?>(null) }
    val weekStart = CalendarDate(weekStartIso)
    val selected = selectedIso?.let(::CalendarDate)
    // Every displayed week, past or future, is loaded; the mirror stays the offline fallback.
    LaunchedEffect(weekStartIso) {
        model.load(PlanRange(weekStart, DefaultCalendarRules.addDays(weekStart, LAST_DAY)))
    }
    // A coach change or a day change reloads the same week when the tab is shown again.
    ReloadPlansWhenStale(model)
    PlanListScreen(
        state = state,
        actions =
            object : PlanListActions {
                override fun start(plan: Plan) = starter.start(nav, plan)

                override fun skip(plan: Plan) = model.skip(plan.id)

                override fun delete(plan: Plan) = model.delete(plan.id)

                override fun newTemplate() = nav.navigate(PlanningRoute.NEW_TEMPLATE)

                override fun newPlan(date: CalendarDate?) = nav.navigate(PlanningRoute.newPlan(date))

                override fun editTemplate(template: Template) = nav.navigate(PlanningRoute.template(template.id))

                override fun deleteTemplate(template: Template) = model.deleteTemplate(template)

                override fun pause(
                    template: Template,
                    paused: Boolean,
                ) = model.setPaused(template, paused)

                override fun dismissFailure() = model.dismissFailure()
            },
        loadExercise = loadExercise,
        selectedDay = selected,
        week = {
            planWeekOverview(
                weekStart = weekStart,
                selected = selected,
                today = today,
                actions =
                    WeekStripActions(
                        onPrevious = {
                            weekStartIso = DefaultCalendarRules.addDays(weekStart, -DAYS_PER_WEEK).iso
                            selectedIso = selected?.let { DefaultCalendarRules.addDays(it, -DAYS_PER_WEEK).iso }
                        },
                        onNext = {
                            weekStartIso = DefaultCalendarRules.addDays(weekStart, DAYS_PER_WEEK).iso
                            selectedIso = selected?.let { DefaultCalendarRules.addDays(it, DAYS_PER_WEEK).iso }
                        },
                        onToday = {
                            weekStartIso = DefaultCalendarRules.isoWeekStart(today).iso
                            selectedIso = today.iso
                        },
                        onSelect = { day -> selectedIso = if (day == selected) null else day.iso },
                    ),
            )
        },
    )
}

/** What the week strip can do; the Plan root moves the week and the selection. */
class WeekStripActions(
    val onPrevious: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onToday: () -> Unit = {},
    val onSelect: (CalendarDate) -> Unit = {},
)

/**
 * The week strip: the date range, arrows to other weeks, "Aktuelle Woche" when away, and seven compact
 * day chips. Selecting a day narrows the list below; selecting it again shows the whole week.
 */
@OptIn(ExperimentalMaterial3Api::class) // Surface with onClick is still experimental in Material 3.
internal fun LazyListScope.planWeekOverview(
    weekStart: CalendarDate,
    selected: CalendarDate?,
    today: CalendarDate,
    actions: WeekStripActions,
) {
    val currentWeek = weekStart == DefaultCalendarRules.isoWeekStart(today)
    item(key = "week") {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(actions.onPrevious) {
                    Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.plan_week_previous))
                }
                Text(
                    weekRange(weekStart, currentLocale()),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                IconButton(actions.onNext) {
                    Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.plan_week_next))
                }
            }
            if (!currentWeek) {
                TextButton(actions.onToday) { Text(stringResource(R.string.plan_week_current)) }
            }
            // Tight spacing fits all seven on a normal Pixel; a narrow screen or large type scrolls.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Dash.unit)) {
                items((0 until DAYS_PER_WEEK).map { DefaultCalendarRules.addDays(weekStart, it) }) { day ->
                    DayChip(day, selected = day == selected, today = day == today) { actions.onSelect(day) }
                }
            }
        }
    }
}

/** One compact day: the weekday over the day number. Orange when selected, outlined when today. */
@OptIn(ExperimentalMaterial3Api::class) // Surface with onClick is still experimental in Material 3.
@Composable
private fun DayChip(
    day: CalendarDate,
    selected: Boolean,
    today: Boolean,
    onClick: () -> Unit,
) {
    val date = LocalDate.parse(day.iso)
    val name = date.dayOfWeek.getDisplayName(TextStyle.SHORT, currentLocale()).take(2)
    Surface(
        onClick = onClick,
        selected = selected,
        shape = Dash.chipRadius,
        color = if (selected) dashColors().kraftFill else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
        border =
            BorderStroke(
                1.dp,
                if (today) dashColors().kraft else MaterialTheme.colorScheme.outlineVariant,
            ),
        modifier = Modifier.heightIn(min = Dash.touchTarget).widthIn(min = 40.dp),
    ) {
        Column(
            Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(name, style = MaterialTheme.typography.labelSmall)
            Text(
                date.dayOfMonth.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (today) FontWeight.Bold else FontWeight.Normal,
            )
        }
    }
}

private fun weekRange(
    start: CalendarDate,
    locale: Locale,
): String {
    val from = LocalDate.parse(start.iso)
    val format = DateTimeFormatter.ofPattern("d. MMM", locale)
    return "${from.format(format)} – ${from.plusDays(LAST_DAY.toLong()).format(format)}"
}
