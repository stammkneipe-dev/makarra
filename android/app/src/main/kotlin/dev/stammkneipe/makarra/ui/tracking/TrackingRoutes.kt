package dev.stammkneipe.makarra.ui.tracking

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.MeasurementApi
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.signedIn
import dev.stammkneipe.makarra.widget.WidgetRefresher

/** Routes inside the Tracking and Verlauf graphs, so the bar keeps the tab selected. */
object TrackingRoute {
    const val BIKE_NEW = "tracking/bike/new"
    const val SWIM_NEW = "tracking/swim/new"
    private const val SESSION = "history/session"
    const val ID = "id"

    fun session(id: String) = "$SESSION/$id"

    internal const val SESSION_PATTERN = "$SESSION/{$ID}"
}

/** The pages of the Tracking tab, like iOS `Tracker`. */
enum class TrackerPage(
    val title: Int,
) {
    Weight(R.string.tracking_page_weight),
    Measurements(R.string.tracking_page_measurements),
    Bike(R.string.tracking_page_bike),
    Swim(R.string.tracking_page_swim),
}

/**
 * #162 and #163: the Tracking tab with weight, bike, and swim, and the sheets it opens. [import] is the
 * Health Connect import of #167, run when a page resumes.
 */
fun trackingTab(
    deps: TrackingDeps,
    measurements: MeasurementApi,
    import: TrackingImport = TrackingImport.None,
    widgets: WidgetRefresher = WidgetRefresher.None,
): TabContent {
    val refresh: suspend () -> Unit = { deps.mirror.refreshSessions() }
    return TabContent(
        start = { nav -> TrackingStart(nav, deps, measurements, import, widgets) },
        routes = { nav ->
            composable(TrackingRoute.BIKE_NEW) {
                val model = viewModel { BikeViewModel(deps.api, deps.today(), refresh, deps.onUnauthorized) }
                val state by model.state.collectAsStateWithLifecycle()
                LaunchedEffect(state.status) { if (state.status == FormStatus.Saved) nav.popBackStack() }
                BikeSheet(state, deps.today(), model::edit, model::submit) { nav.popBackStack() }
            }
            composable(TrackingRoute.SWIM_NEW) {
                val model = viewModel { SwimViewModel(deps.api, deps.today(), refresh, deps.onUnauthorized) }
                val state by model.state.collectAsStateWithLifecycle()
                LaunchedEffect(state.status) { if (state.status == FormStatus.Saved) nav.popBackStack() }
                SwimSheet(state, deps.today(), model::edit, model::submit) { nav.popBackStack() }
            }
        },
    )
}

/** #162: the Verlauf tab, and the read-only strength detail below it. */
fun historyTab(deps: TrackingDeps): TabContent =
    TabContent(
        start = { nav ->
            val model = viewModel(key = "history") { HistoryViewModel(deps) }
            val state by model.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { model.load() }
            HistoryScreen(state, sessionActions(model) { nav.navigate(TrackingRoute.session(it.id)) })
        },
        routes = { nav ->
            composable(TrackingRoute.SESSION_PATTERN) { entry ->
                val id = entry.arguments?.getString(TrackingRoute.ID).orEmpty()
                val session by produceState<Session.Strength?>(null, id) { value = strengthOf(deps, id) }
                val week by produceState<WeekStat?>(null, session) {
                    value = session?.let { weekOf(deps, it.performedOn) }
                }
                StrengthDetailScreen(session, week) { nav.popBackStack() }
            }
        },
    )

/** The server's week holding [date] for the share card (#172); null when unread, then no ring. */
private suspend fun weekOf(
    deps: TrackingDeps,
    date: CalendarDate,
): WeekStat? =
    when (val weeks = signedIn(deps.onUnauthorized) { deps.api.weeks() }) {
        is Call.Ok -> weeks.value.weeks.firstOrNull { date.iso in it.weekStart.iso..it.weekEnd.iso }
        is Call.Err -> null
    }

/** The mirror's copy of [id]; refreshed once when the mirror does not hold it yet. */
private suspend fun strengthOf(
    deps: TrackingDeps,
    id: String,
): Session.Strength? {
    fun find(list: List<Session>) = list.filterIsInstance<Session.Strength>().firstOrNull { it.id == id }
    find(deps.mirror.sessions())?.let { return it }
    signedIn(deps.onUnauthorized) { deps.mirror.refreshSessions() }
    return find(deps.mirror.sessions())
}

private fun sessionActions(
    model: HistoryViewModel,
    open: (Session) -> Unit,
) = object : HistoryActions {
    override fun select(filter: WorkoutType?) = model.select(filter)

    override fun open(session: Session) = open(session)

    override fun delete(session: Session) = model.delete(session)

    override fun dismissFailure() = model.dismissFailure()
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun TrackingStart(
    nav: NavHostController,
    deps: TrackingDeps,
    measurementsApi: MeasurementApi,
    import: TrackingImport,
    widgets: WidgetRefresher,
) {
    var page by rememberSaveable { mutableStateOf(TrackerPage.Weight) }
    val weight = viewModel(key = "weight") { WeightViewModel(deps, widgets) }
    val weightState by weight.state.collectAsStateWithLifecycle()
    val measurements =
        viewModel(key = "measurements") {
            MeasurementViewModel(measurementsApi, deps::today, deps.onUnauthorized)
        }
    val measurementState by measurements.state.collectAsStateWithLifecycle()
    val rides = viewModel(key = "rides") { HistoryViewModel(deps, WorkoutType.Bike) }
    val swims = viewModel(key = "swims") { HistoryViewModel(deps, WorkoutType.Swim) }
    val ridesState by rides.state.collectAsStateWithLifecycle()
    val swimsState by swims.state.collectAsStateWithLifecycle()
    // Back from a sheet or the app: each list reads the server again, so a replayed create shows once.
    // #167: the Health Connect import of the page runs first, foreground only (ADR-022).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(page, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            signedIn(deps.onUnauthorized) { import.run(page) }
            when (page) {
                TrackerPage.Weight -> weight.load()
                TrackerPage.Measurements -> measurements.load()
                TrackerPage.Bike -> rides.load()
                TrackerPage.Swim -> swims.load()
            }
        }
    }
    if (trackingSheets(weight, weightState, measurements, measurementState, deps.today())) return
    val weekStart = DefaultCalendarRules.isoWeekStart(deps.today())
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.destination_tracking)) },
                actions = { TrackingAddButton(page, weight, measurements, nav) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            item { PagePicker(page) { page = it } }
            when (page) {
                TrackerPage.Weight -> weightPage(weightState, weightActions(weight))
                TrackerPage.Measurements ->
                    measurementPage(measurementState, measurementActions(measurements))
                TrackerPage.Bike -> sessionPage(ridesState, weekStart, sessionActions(rides) {})
                TrackerPage.Swim -> sessionPage(swimsState, weekStart, sessionActions(swims) {})
            }
        }
    }
}

/** One open sheet at a time; true when it took the screen. */
@Composable
private fun trackingSheets(
    weight: WeightViewModel,
    weightState: WeightState,
    measurements: MeasurementViewModel,
    measurementState: MeasurementState,
    today: CalendarDate,
): Boolean {
    val weightSheet = weightState.sheet
    val measurementSheet = measurementState.sheet
    return when {
        weightSheet != null -> {
            BackHandler(onBack = weight::closeSheet)
            WeightSheet(weightSheet, today, weight::change, weight::submit, weight::closeSheet)
            true
        }
        measurementSheet != null -> {
            BackHandler(onBack = measurements::closeSheet)
            MeasurementSheet(
                measurementSheet,
                today,
                measurements::change,
                measurements::submit,
                measurements::closeSheet,
            )
            true
        }
        else -> false
    }
}

@Composable
private fun PagePicker(
    selected: TrackerPage,
    onSelect: (TrackerPage) -> Unit,
) {
    val pages = TrackerPage.entries
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        pages.forEachIndexed { index, page ->
            SegmentedButton(
                selected = page == selected,
                onClick = { onSelect(page) },
                shape = SegmentedButtonDefaults.itemShape(index, pages.size),
                colors =
                    SegmentedButtonDefaults.colors(
                        activeContainerColor =
                            when (page) {
                                TrackerPage.Weight,
                                TrackerPage.Measurements,
                                -> MaterialTheme.colorScheme.tertiaryContainer
                                TrackerPage.Bike -> dashColors().radSoft
                                TrackerPage.Swim -> dashColors().wasserSoft
                            },
                    ),
                modifier = Modifier.heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(page.title), maxLines = 1) }
        }
    }
}

/** The toolbar add action: the current tracker's entry, opened in place (iOS `Eintragen`). */
@Composable
private fun TrackingAddButton(
    page: TrackerPage,
    weight: WeightViewModel,
    measurements: MeasurementViewModel,
    nav: NavHostController,
) {
    IconButton(
        onClick = {
            when (page) {
                TrackerPage.Weight -> weight.open(null)
                TrackerPage.Measurements -> measurements.open(null)
                TrackerPage.Bike -> nav.navigate(TrackingRoute.BIKE_NEW)
                TrackerPage.Swim -> nav.navigate(TrackingRoute.SWIM_NEW)
            }
        },
        modifier = Modifier.heightIn(min = Dash.touchTarget),
    ) {
        Icon(
            painterResource(R.drawable.ic_add),
            contentDescription = stringResource(R.string.tracking_add_entry),
        )
    }
}

/** The bike or swim page: this week's metrics first, then that type's sessions with delete. */
private fun LazyListScope.sessionPage(
    state: HistoryState,
    weekStart: CalendarDate,
    actions: HistoryActions,
) {
    if (state.offline) item { Muted(stringResource(R.string.tracking_offline_list)) }
    state.failure?.let { failure -> item { StatusText(FormStatus.Failed(failure)) } }
    when (val sessions = state.sessions) {
        Load.Loading -> item { Spinner() }
        is Load.Failed -> item { StatusText(FormStatus.Failed(sessions.failure)) }
        is Load.Ready -> {
            item { WeekMetrics(sessions.value, weekStart) }
            if (sessions.value.isEmpty()) {
                item { DashCard { Muted(stringResource(R.string.tracking_history_empty)) } }
            } else {
                items(sessions.value, key = { it.id }) { session ->
                    DashCard { SessionRow(session, actions) }
                }
            }
        }
    }
}
