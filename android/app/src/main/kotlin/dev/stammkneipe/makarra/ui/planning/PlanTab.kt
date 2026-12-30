package dev.stammkneipe.makarra.ui.planning

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import dev.stammkneipe.makarra.model.ProgramRunStatus
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.programs.ProgramListViewModel
import dev.stammkneipe.makarra.ui.programs.ProgramRoute
import dev.stammkneipe.makarra.ui.programs.programRoutes
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val DAYS_PER_WEEK = 7
private const val LAST_DAY = DAYS_PER_WEEK - 1

/**
 * The Plan tab: "Mein Trainingsplan" with the running program or routines, the week overview with its
 * dates, plans chronologically with their origin and status, then the templates and routines. Planning
 * and program screens live in this graph, so Today and the profile open them here.
 */
fun planTab(
    deps: PlanningDeps,
    starter: PlanStarter,
    loadExercises: suspend () -> List<Exercise> = { emptyList() },
    loadExercise: suspend (String) -> Exercise? = { null },
): TabContent =
    TabContent(
        start = { nav -> PlanRoot(nav, deps, starter, loadExercises, loadExercise) },
        routes = { nav ->
            planningRoutes(nav, deps, starter, loadExercises, loadExercise)
            programRoutes(nav, deps, loadExercise)
        },
    )

@Suppress("LongMethod") // The tab root wires its models, week state, list, editor, and three sheets.
@Composable
private fun PlanRoot(
    nav: NavHostController,
    deps: PlanningDeps,
    starter: PlanStarter,
    loadExercises: suspend () -> List<Exercise>,
    loadExercise: suspend (String) -> Exercise?,
) {
    val model =
        viewModel(key = "plan-tab") {
            PlanListViewModel(deps.api, deps.mirror, deps.queue, deps.clock, deps.onUnauthorized)
        }
    val state by model.state.collectAsStateWithLifecycle()
    val programsModel =
        viewModel(key = "plan-tab-programs") {
            ProgramListViewModel(deps.api, deps.locale, deps.onUnauthorized)
        }
    val programs by programsModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(programsModel) { programsModel.load() }
    val scope = rememberCoroutineScope()
    val editsModel =
        viewModel(key = "plan-tab-edits") {
            PlanEditViewModel(deps) {
                scope.launch {
                    model.load()
                    programsModel.load()
                }
            }
        }
    val edits by editsModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(editsModel) { editsModel.loadCapabilities() }
    val today = state.today ?: DefaultCalendarRules.berlinToday(deps.clock())
    // Saved as ISO text: CalendarDate is a value class and the Bundle saver does not know it.
    var weekStartIso by rememberSaveable { mutableStateOf(DefaultCalendarRules.isoWeekStart(today).iso) }
    var selectedIso by rememberSaveable { mutableStateOf<String?>(null) }
    var routinesOpen by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val weekStart = CalendarDate(weekStartIso)
    val selected = selectedIso?.let(::CalendarDate)
    // Every displayed week, past or future, is loaded; the mirror stays the offline fallback.
    LaunchedEffect(weekStartIso) {
        model.load(PlanRange(weekStart, DefaultCalendarRules.addDays(weekStart, LAST_DAY)))
    }
    // A coach change or a day change reloads the same week when the tab is shown again.
    ReloadPlansWhenStale(model)
    val weekPlans = (state.plans as? Load.Ready)?.value.orEmpty()
    val routines = (state.templates as? Load.Ready)?.value.orEmpty().planningRoutines()
    val run = programs.run?.takeIf { it.status == ProgramRunStatus.Active }
    val series =
        buildList {
            run?.let { add(SeriesRef.Program(it)) }
            routines.forEach { add(SeriesRef.Routine(it)) }
        }
    PlanListScreen(
        state = state,
        actions =
            object : PlanListActions {
                override fun start(plan: Plan) = starter.start(nav, plan)

                override fun skip(plan: Plan) = model.skip(plan.id)

                override fun delete(plan: Plan) = model.delete(plan.id)

                override fun move(plan: Plan) = editsModel.openMove(plan, today)

                override fun edit(plan: Plan) = editsModel.openUnit(plan, today, edits.capabilities)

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
        flags =
            PlanListFlags(
                selectedDay = selected,
                unitActions =
                    UnitActions(
                        move = edits.capabilities?.move == true,
                        edit = edits.capabilities?.editExercises == true,
                    ),
                autoPlans = run != null || routines.isNotEmpty(),
            ),
        header = {
            item(key = "active-plan") {
                PlanActiveCard(
                    program = run,
                    routines = routines,
                    actions =
                        PlanActiveActions(
                            adjust = { editsModel.openAdjust(series, edits.capabilities) },
                            routines = { routinesOpen = true },
                            chooseProgram = { nav.navigate(ProgramRoute.LIST) },
                            createRoutine = { nav.navigate(PlanningRoute.NEW_TEMPLATE) },
                        ),
                )
            }
        },
        week = {
            planWeekOverview(
                weekStart = weekStart,
                sessions = state.weekSessions(),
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
    val unit = edits.unit
    if (unit != null) {
        BackHandler(enabled = !picking) { editsModel.closeUnit() }
        if (picking) {
            PickScreen(
                load = loadExercises,
                onPick = {
                    editsModel.addUnitExercise(it)
                    picking = false
                },
                onBack = { picking = false },
            )
        } else {
            PlanUnitEditorScreen(
                unit = unit,
                failure = edits.failure,
                actions =
                    UnitEditorActions(
                        edit = editsModel::editUnit,
                        addExercise = { picking = true },
                        chooseScope = editsModel::chooseScope,
                        save = editsModel::saveUnit,
                        applyPreview = editsModel::applyUnitSeries,
                        back = editsModel::closeUnit,
                    ),
            )
        }
        return
    }
    edits.move?.let { move ->
        PlanMoveSheet(
            move = move,
            failure = edits.failure,
            onPick = { day ->
                editsModel.chooseMoveDate(day)
                editsModel.checkMoveTarget(weekPlans)
            },
            onConfirm = editsModel::confirmMove,
            onClose = editsModel::closeMove,
        )
    }
    edits.adjust?.let { adjust ->
        PlanAdjustSheet(
            adjust = adjust,
            failure = edits.failure,
            actions =
                PlanAdjustActions(
                    choose = editsModel::chooseSeries,
                    toggleDay = editsModel::toggleAdjustDay,
                    scope = editsModel::setAdjustScope,
                    skip = editsModel::toggleAdjustSkip,
                    submit = editsModel::submitAdjust,
                    close = editsModel::closeAdjust,
                ),
        )
    }
    edits.notice?.let { notice ->
        AlertDialog(
            onDismissRequest = editsModel::dismissNotice,
            text = { Text(stringResource(notice)) },
            confirmButton = {
                TextButton(onClick = editsModel::dismissNotice) { Text(stringResource(R.string.planning_ok)) }
            },
        )
    }
    if (routinesOpen) {
        RoutinesDialog(
            routines = routines,
            onEdit = {
                routinesOpen = false
                nav.navigate(PlanningRoute.template(it.id))
            },
            onNew = {
                routinesOpen = false
                nav.navigate(PlanningRoute.NEW_TEMPLATE)
            },
            onClose = { routinesOpen = false },
        )
    }
}

internal fun PlanListState.weekSessions(): Map<CalendarDate, List<String>> {
    val strength = (plans as? Load.Ready)?.value.orEmpty().map { it.plannedOn to it.title }
    val endurance = (endurancePlans as? Load.Ready)?.value.orEmpty().map { it.plannedOn to it.title }
    return (strength + endurance).groupBy({ it.first }, { it.second })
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
    sessions: Map<CalendarDate, List<String>> = emptyMap(),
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
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    textAlign = TextAlign.Center,
                )
                IconButton(actions.onNext) {
                    Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.plan_week_next))
                }
            }
            if (!currentWeek) {
                TextButton(actions.onToday) { Text(stringResource(R.string.plan_week_current)) }
            }
            WeekdayGrid { weekday, label, cell ->
                val date = DefaultCalendarRules.addDays(weekStart, weekday - Weekdays.MONDAY)
                val day = WeekdayCell(date, label, today == date, sessions[date].orEmpty())
                DayChip(day, selected == date, cell) { actions.onSelect(date) }
            }
        }
    }
}

private data class WeekdayCell(
    val date: CalendarDate,
    val label: String,
    val today: Boolean,
    val sessions: List<String>,
)

@Composable
private fun DayChip(
    day: WeekdayCell,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val title = dayTitle(day.date, currentLocale())
    val todayLabel = if (day.today) stringResource(R.string.plan_week_today) else null
    val details = (listOfNotNull(todayLabel) + day.sessions).joinToString(", ")
    val ink = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        selected = selected,
        shape = Dash.controlRadius,
        color = if (selected) dashColors().kraftFill else MaterialTheme.colorScheme.surface,
        contentColor = ink,
        border = if (day.today && !selected) BorderStroke(1.dp, dashColors().kraft) else null,
        modifier =
            modifier.semantics {
                contentDescription = title
                if (details.isNotBlank()) stateDescription = details
            },
    ) {
        Column(
            Modifier.padding(vertical = Dash.row),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                day.label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) ink else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                LocalDate.parse(day.date.iso).dayOfMonth.toString(),
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = if (day.today || selected) FontWeight.ExtraBold else FontWeight.Medium,
            )
            val marker = if (selected) ink else dashColors().kraft
            Spacer(
                Modifier
                    .padding(top = Dash.unit)
                    .size(6.dp)
                    .background(if (day.sessions.isEmpty()) Color.Transparent else marker, CircleShape),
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
