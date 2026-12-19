package dev.stammkneipe.makarra.ui.programs

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.signedIn

/** Program routes inside the Kraft tab's graph. */
object ProgramRoute {
    const val LIST = "programs"
    const val COMPOSE = "programs/compose"
    private const val DETAIL = "programs/program"
    const val ID = "id"

    fun detail(id: String) = "$DETAIL/$id"

    internal const val DETAIL_PATTERN = "$DETAIL/{$ID}"
}

/** The program list, the composer, and one program with its start flow. */
fun NavGraphBuilder.programRoutes(
    nav: NavHostController,
    deps: PlanningDeps,
    loadExercise: suspend (String) -> Exercise? = { null },
) {
    composable(ProgramRoute.LIST) {
        val model = viewModel { ProgramListViewModel(deps.api, deps.locale, deps.onUnauthorized) }
        val state by model.state.collectAsStateWithLifecycle()
        // Without own templates there is nothing to compose from (iOS `ownPlanEntry`).
        val hasTemplates by produceState(false) {
            value = deps.mirror.templates().isNotEmpty()
            signedIn(deps.onUnauthorized) { deps.mirror.refreshTemplates() }
            value = deps.mirror.templates().isNotEmpty()
        }
        // Back from a start or the composer: the list shows the server's rows.
        LaunchedEffect(Unit) { model.load() }
        ProgramListScreen(
            state = state,
            hasTemplates = hasTemplates,
            actions =
                object : ProgramListActions {
                    override fun open(program: Program) = nav.navigate(ProgramRoute.detail(program.id))

                    override fun delete(program: Program) = model.delete(program)

                    override fun compose() = nav.navigate(ProgramRoute.COMPOSE)

                    override fun dismissFailure() = model.dismissFailure()

                    override fun back() {
                        nav.popBackStack()
                    }
                },
        )
    }
    composable(ProgramRoute.COMPOSE) {
        val model = viewModel { ProgramComposerViewModel(deps.api, deps.mirror, deps.onUnauthorized) }
        val state by model.state.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { model.loadTemplates() }
        val created = state.created
        LaunchedEffect(created) {
            if (created != null) {
                nav.popBackStack()
                nav.navigate(ProgramRoute.detail(created.id))
            }
        }
        ProgramComposerScreen(state, model::edit, model::save) { nav.popBackStack() }
    }
    composable(ProgramRoute.DETAIL_PATTERN) { entry ->
        val id = entry.arguments?.getString(ProgramRoute.ID).orEmpty()
        val detail = viewModel { ProgramDetailViewModel(id, deps.api, deps.locale, deps.onUnauthorized) }
        val starting = viewModel { ProgramStartViewModel(deps.api, deps.mirror, deps.onUnauthorized) }
        val state by detail.state.collectAsStateWithLifecycle()
        val form by starting.form.collectAsStateWithLifecycle()
        val start by starting.state.collectAsStateWithLifecycle()
        val routines by starting.routines.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) {
            detail.load()
            starting.loadRoutines()
        }
        val program = state.program
        LaunchedEffect(program) { if (program is Load.Ready) starting.prepare(program.value) }
        ProgramDetailScreen(
            state = state,
            view = StartView(form, form.overlapping(routines), start),
            actions = ProgramDetailActions(id, detail, starting),
            onBack = { nav.popBackStack() },
            loadExercise = loadExercise,
        )
    }
}
