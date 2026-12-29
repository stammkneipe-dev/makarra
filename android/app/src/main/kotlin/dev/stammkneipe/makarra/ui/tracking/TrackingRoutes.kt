package dev.stammkneipe.makarra.ui.tracking

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.MeasurementApi
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.LocalProfileAccess
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.signedIn
import dev.stammkneipe.makarra.widget.WidgetRefresher

/** Routes inside the Tracking and Verlauf graphs, so the bar keeps the tab selected. */
object TrackingRoute {
    const val BIKE_NEW = "tracking/bike/new"
    const val SWIM_NEW = "tracking/swim/new"
    private const val SESSION = "history/session"
    private const val TRACKED = "tracking/session"
    const val ID = "id"

    /** A workout opened from Verlauf. */
    fun session(id: String) = "$SESSION/$id"

    /** A ride or swim opened from its Tracking page, like iOS `BikeTracker` and `SwimTracker`. */
    fun tracked(id: String) = "$TRACKED/$id"

    internal const val SESSION_PATTERN = "$SESSION/{$ID}"
    internal const val TRACKED_PATTERN = "$TRACKED/{$ID}"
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
    loadExercises: suspend () -> List<Exercise> = { emptyList() },
): TabContent =
    TabContent(
        start = { nav -> TrackingStart(nav, deps, TrackingBody(measurements, import, widgets)) },
        routes = { nav ->
            trackingFormRoutes(nav, deps)
            workoutDetailRoute(TrackingRoute.TRACKED_PATTERN, nav, deps, loadExercises)
        },
    )

/** The bike and swim entry forms, shared by the Körper section and the old Tracking tab. */
internal fun NavGraphBuilder.trackingFormRoutes(
    nav: NavHostController,
    deps: TrackingDeps,
) {
    val refresh: suspend () -> Unit = { deps.mirror.refreshSessions() }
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
}

/** #162: the Verlauf tab, and the workout detail below it (iOS `VerlaufView` → `WorkoutDetail`). */
fun historyTab(
    deps: TrackingDeps,
    loadExercises: suspend () -> List<Exercise> = { emptyList() },
): TabContent =
    TabContent(
        start = { nav ->
            val model = viewModel(key = "history") { HistoryViewModel(deps) }
            val state by model.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { model.load() }
            HistoryScreen(state, sessionActions(model) { nav.navigate(TrackingRoute.session(it.id)) })
        },
        routes = { nav -> workoutDetailRoute(TrackingRoute.SESSION_PATTERN, nav, deps, loadExercises) },
    )

/**
 * The detail of one logged workout under [pattern]. The editor reads the mirror first, then the server; a
 * delete goes back to the list. "Übung hinzufügen" opens the catalog picker without bike, which is a session.
 */
internal fun NavGraphBuilder.workoutDetailRoute(
    pattern: String,
    nav: NavHostController,
    deps: TrackingDeps,
    loadExercises: suspend () -> List<Exercise>,
) {
    composable(pattern) { entry ->
        val id = entry.arguments?.getString(TrackingRoute.ID).orEmpty()
        val model = viewModel(key = "workout-$id") { WorkoutEditorViewModel(deps, id) }
        val state by model.state.collectAsStateWithLifecycle()
        var picking by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(id) { model.load() }
        LaunchedEffect(state.deleted) { if (state.deleted) nav.popBackStack() }
        val performedOn = state.session?.performedOn
        val week by produceState<WeekStat?>(null, performedOn) {
            value = performedOn?.let { weekOf(deps, it) }
        }
        if (picking) {
            BackHandler { picking = false }
            ExercisePickScreen(loadExercises, onPick = {
                model.addExercise(it)
                picking = false
            }) { picking = false }
            return@composable
        }
        WorkoutDetailScreen(
            state,
            model,
            DetailContext(
                deps.today(),
                week,
                onAddExercise = { picking = true },
                onBack = { nav.popBackStack() },
                strava = StravaExportHandle(deps.api),
            ),
        )
    }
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

/** The body trackers' inputs: the measurement API, the Health import of the page, and the widgets. */
class TrackingBody(
    val measurements: MeasurementApi,
    val import: TrackingImport = TrackingImport.None,
    val widgets: WidgetRefresher = WidgetRefresher.None,
)

// One screen wiring the four tracker pages and their sheets; splitting it would pass the same ten states on.
@Suppress("LongMethod")
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
internal fun TrackingStart(
    nav: NavHostController,
    deps: TrackingDeps,
    body: TrackingBody,
    embedded: Boolean = false,
) {
    var page by rememberSaveable { mutableStateOf(TrackerPage.Weight) }
    val weight = viewModel(key = "weight") { WeightViewModel(deps, body.widgets) }
    val weightState by weight.state.collectAsStateWithLifecycle()
    val measurements =
        viewModel(key = "measurements") {
            MeasurementViewModel(body.measurements, deps::today, deps.onUnauthorized)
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
            signedIn(deps.onUnauthorized) { body.import.run(page) }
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
    val openTracked: (Session) -> Unit = { nav.navigate(TrackingRoute.tracked(it.id)) }
    val rows: LazyListScope.() -> Unit = {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PagePicker(page, Modifier.weight(1f)) { page = it }
                if (embedded) TrackingAddButton(page, weight, measurements, nav)
            }
        }
        when (page) {
            TrackerPage.Weight -> weightPage(weightState, weightActions(weight))
            TrackerPage.Measurements ->
                measurementPage(measurementState, measurementActions(measurements))
            TrackerPage.Bike -> sessionPage(ridesState, weekStart, sessionActions(rides, openTracked))
            TrackerPage.Swim -> sessionPage(swimsState, weekStart, sessionActions(swims, openTracked))
        }
    }
    if (embedded) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) { rows() }
    } else {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.progress_body)) },
                    actions = {
                        TrackingAddButton(page, weight, measurements, nav)
                        LocalProfileAccess.current?.invoke()
                    },
                )
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(Dash.edge),
                verticalArrangement = Arrangement.spacedBy(Dash.gap),
            ) { rows() }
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
    modifier: Modifier = Modifier,
    onSelect: (TrackerPage) -> Unit,
) {
    val pages = TrackerPage.entries
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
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
                    SessionRow(session, actions)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}
