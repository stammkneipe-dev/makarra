package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.SessionProposalEntry
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.CatalogDeps
import dev.stammkneipe.makarra.ui.exercises.ExercisePicker
import dev.stammkneipe.makarra.ui.exercises.MachineSettingsDeps
import dev.stammkneipe.makarra.ui.planning.PlanStarter
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.planningRoutes
import dev.stammkneipe.makarra.ui.programs.programRoutes
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.stats.statsRoutes

/**
 * What the live workout and session builder read: the cached catalog, the server's ranked swap
 * suggestions, and its session proposal. Tests and previews use the empty default.
 */
data class ExerciseSources(
    val load: suspend () -> List<Exercise> = { emptyList() },
    val similar: suspend (String) -> List<Exercise> = { emptyList() },
    val propose: suspend (List<Muscle>) -> List<SessionProposalEntry> = { emptyList() },
    /** One full exercise row from the local mirror, so how-to works offline. */
    val info: (suspend (String) -> Exercise?)? = null,
    /** Machine settings API for "Einstellungen merken" in the live exercise menu; null hides the action. */
    val settings: MachineSettingsDeps? = null,
    /** Own-exercise create from the live picker ("„x“ als eigene Übung anlegen"); null hides the row. */
    val create: CatalogDeps? = null,
) {
    /** The full row for one exercise id, from the mirror when wired and the loaded catalog otherwise. */
    suspend fun exercise(id: String): Exercise? = info?.invoke(id) ?: load().firstOrNull { it.id == id }
}

/** Routes inside the Kraft tab's graph. */
object TrainingRoute {
    const val PICK = "training/pick"
    const val BUILDER = "training/builder"
}

/**
 * The Kraft tab: the live workout, and the exercise picker it opens as a route below it. With [planning] the
 * start screen also lists today's plans and opens plans, templates, and programs (#160, #161), all inside
 * the Kraft graph so the bar keeps Kraft selected.
 */
fun kraftTab(
    model: LiveWorkoutViewModel,
    today: () -> CalendarDate,
    sources: ExerciseSources,
    planning: PlanningDeps? = null,
    stats: StatsDeps? = null,
): TabContent {
    val starter = PlanStarter(model, today)
    return TabContent(
        minimizeTabsOnScroll = { model.state.collectAsStateWithLifecycle().value is LiveState.Active },
        start = { nav ->
            KraftScreen(
                model,
                today,
                onAddExercise = { nav.navigate(TrainingRoute.PICK) },
                sources = sources,
                idle = { onStartFree ->
                    KraftOverview(
                        nav,
                        planning,
                        stats,
                        starter,
                        KraftStarts(
                            startFree = onStartFree,
                            openBuilder = { nav.navigate(TrainingRoute.BUILDER) },
                        ),
                        loadExercise = sources::exercise,
                    )
                },
            )
        },
        routes = { nav ->
            composable(TrainingRoute.PICK) {
                PickExerciseScreen(
                    load = sources.load,
                    create = sources.create,
                    onPick = { exercise ->
                        model.addExercise(exercise)
                        nav.popBackStack()
                    },
                    onBack = { nav.popBackStack() },
                )
            }
            builderRoute(model, today, sources, nav)
            planning?.let { deps ->
                planningRoutes(nav, deps, starter, sources.load, sources::exercise)
                programRoutes(nav, deps, sources::exercise)
            }
            stats?.let { statsRoutes(nav, it) }
        },
    )
}

/** The body-map builder: muscles in, the server's proposal out, then the normal live start. */
private fun NavGraphBuilder.builderRoute(
    model: LiveWorkoutViewModel,
    today: () -> CalendarDate,
    sources: ExerciseSources,
    nav: NavHostController,
) {
    composable(TrainingRoute.BUILDER) {
        val builder = viewModel { SessionBuilderViewModel(sources.propose) }
        val state by builder.state.collectAsStateWithLifecycle()
        val title = stringResource(R.string.training_free_title)
        SessionBuilderScreen(
            state = state,
            actions =
                SessionBuilderActions(
                    toggle = builder::toggle,
                    editSelection = builder::editSelection,
                    load = builder::load,
                    remove = builder::remove,
                    swap = builder::replace,
                    add = builder::add,
                    start = {
                        model.startWith(state.exercises, title, today())
                        nav.popBackStack()
                    },
                    back = { nav.popBackStack() },
                ),
            loadCatalog = sources.load,
        )
    }
}

/** #154's [ExercisePicker] without bike exercises: a bike ride is a session of its own, not a set. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun PickExerciseScreen(
    load: suspend () -> List<Exercise>,
    create: CatalogDeps?,
    onPick: (Exercise) -> Unit,
    onBack: () -> Unit,
) {
    val onlyMine =
        dev.stammkneipe.makarra.ui.exercises.LocalGymScope.current
            ?.onlyMine
    val exercises by produceState(emptyList<Exercise>(), load, onlyMine) {
        value = load().filter { it.kind != ExerciseKind.Bike }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.training_add_exercise)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding -> ExercisePicker(exercises, onPick, Modifier.padding(padding).fillMaxSize(), create) }
}
