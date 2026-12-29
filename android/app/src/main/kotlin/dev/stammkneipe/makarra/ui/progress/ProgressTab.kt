package dev.stammkneipe.makarra.ui.progress

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.MeasurementApi
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalHeader
import dev.stammkneipe.makarra.ui.ProgressRoute
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.stats.ExerciseStatsScreen
import dev.stammkneipe.makarra.ui.stats.ExerciseStatsState
import dev.stammkneipe.makarra.ui.stats.ExerciseStatsViewModel
import dev.stammkneipe.makarra.ui.stats.KraftStatsBody
import dev.stammkneipe.makarra.ui.stats.KraftStatsViewModel
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.tracking.HistoryActions
import dev.stammkneipe.makarra.ui.tracking.HistoryBody
import dev.stammkneipe.makarra.ui.tracking.HistoryViewModel
import dev.stammkneipe.makarra.ui.tracking.TrackingBody
import dev.stammkneipe.makarra.ui.tracking.TrackingDeps
import dev.stammkneipe.makarra.ui.tracking.TrackingImport
import dev.stammkneipe.makarra.ui.tracking.TrackingRoute
import dev.stammkneipe.makarra.ui.tracking.TrackingStart
import dev.stammkneipe.makarra.ui.tracking.trackingFormRoutes
import dev.stammkneipe.makarra.ui.tracking.workoutDetailRoute
import dev.stammkneipe.makarra.widget.WidgetRefresher

/** The native sub-selection of Fortschritt: what was done, the whole history, and the body data. */
enum class ProgressSection(
    @param:StringRes val title: Int,
) {
    Overview(R.string.progress_overview),
    History(R.string.progress_history),
    Body(R.string.progress_body),
}

/** What the Progress tab needs: stats, the history mirror, the body trackers and their imports. */
class ProgressDeps(
    val stats: StatsDeps,
    val tracking: TrackingDeps,
    val measurements: MeasurementApi,
    val import: TrackingImport = TrackingImport.None,
    val widgets: WidgetRefresher = WidgetRefresher.None,
    val loadExercises: suspend () -> List<Exercise> = { emptyList() },
)

/**
 * Fortschritt: Übersicht (training stats), Verlauf (full history) and Körper (all trackers) under one
 * tab, with their detail screens. Old Tracking and Verlauf links open the matching section.
 */
fun progressTab(deps: ProgressDeps): TabContent {
    val root = @Composable { nav: NavHostController, section: ProgressSection ->
        ProgressRoot(nav, section, deps)
    }
    return TabContent(
        start = { nav -> root(nav, ProgressSection.Overview) },
        routes = { nav ->
            composable(ProgressRoute.HISTORY) { root(nav, ProgressSection.History) }
            composable(ProgressRoute.BODY) { root(nav, ProgressSection.Body) }
            composable(ProgressRoute.EXERCISE_PATTERN) { entry ->
                val id = entry.arguments?.getString(ProgressRoute.ID).orEmpty()
                val model = viewModel { ExerciseStatsViewModel(id, deps.stats.api, deps.stats.onUnauthorized) }
                val state by model.state.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) { model.load() }
                // An id the server does not know: back to the list (#164).
                LaunchedEffect(state) { if (state == ExerciseStatsState.Gone) nav.popBackStack() }
                ExerciseStatsScreen(state = state, onBack = { nav.popBackStack() })
            }
            trackingFormRoutes(nav, deps.tracking)
            workoutDetailRoute(TrackingRoute.SESSION_PATTERN, nav, deps.tracking, deps.loadExercises)
            workoutDetailRoute(TrackingRoute.TRACKED_PATTERN, nav, deps.tracking, deps.loadExercises)
        },
    )
}

@Composable
internal fun ProgressRoot(
    nav: NavHostController,
    initial: ProgressSection,
    deps: ProgressDeps,
) {
    var section by rememberSaveable { mutableStateOf(initial) }
    Scaffold(
        topBar = { JournalHeader(stringResource(R.string.destination_progress)) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            ProgressPicker(section) { section = it }
            when (section) {
                ProgressSection.Overview -> StatsSection(nav, deps.stats, Modifier.weight(1f))
                ProgressSection.History -> HistorySection(nav, deps.tracking, Modifier.weight(1f))
                ProgressSection.Body ->
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                        TrackingStart(
                            nav = nav,
                            deps = deps.tracking,
                            body = TrackingBody(deps.measurements, deps.import, deps.widgets),
                            embedded = true,
                        )
                    }
            }
        }
    }
}

private const val SCROLL_TAB_SCALE = 1.2f

/** Keep full labels reachable at large font sizes and in languages with longer names. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProgressPicker(
    selected: ProgressSection,
    onSelect: (ProgressSection) -> Unit,
) {
    val tabs = @Composable {
        ProgressSection.entries.forEach { entry ->
            Tab(
                selected = selected == entry,
                onClick = { onSelect(entry) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.heightIn(min = Dash.touchTarget),
            ) {
                Text(
                    stringResource(entry.title),
                    Modifier.padding(horizontal = Dash.row, vertical = Dash.gap),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
    }
    if (LocalDensity.current.fontScale > SCROLL_TAB_SCALE) {
        PrimaryScrollableTabRow(
            selectedTabIndex = selected.ordinal,
            containerColor = MaterialTheme.colorScheme.background,
            edgePadding = Dash.gap,
            tabs = tabs,
        )
    } else {
        PrimaryTabRow(
            selectedTabIndex = selected.ordinal,
            containerColor = MaterialTheme.colorScheme.background,
            tabs = tabs,
        )
    }
}

@Composable
private fun StatsSection(
    nav: NavHostController,
    stats: StatsDeps,
    modifier: Modifier,
) {
    val model =
        viewModel(key = "progress-stats") {
            KraftStatsViewModel(stats.api, stats.onUnauthorized, stats.onWeeks, stats.widgets)
        }
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.load() }
    KraftStatsBody(state, { nav.navigate(ProgressRoute.exercise(it.exerciseId)) }, modifier)
}

@Composable
private fun HistorySection(
    nav: NavHostController,
    tracking: TrackingDeps,
    modifier: Modifier,
) {
    val model = viewModel(key = "progress-history") { HistoryViewModel(tracking) }
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.load() }
    HistoryBody(
        state,
        object : HistoryActions {
            override fun select(filter: dev.stammkneipe.makarra.model.WorkoutType?) = model.select(filter)

            override fun open(session: Session) = nav.navigate(TrackingRoute.session(session.id))

            override fun delete(session: Session) = model.delete(session)

            override fun dismissFailure() = model.dismissFailure()
        },
        modifier,
    )
}
