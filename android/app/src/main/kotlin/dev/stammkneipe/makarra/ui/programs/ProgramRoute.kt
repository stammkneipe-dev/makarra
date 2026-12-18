package dev.stammkneipe.makarra.ui.programs

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanStarter
import dev.stammkneipe.makarra.ui.planning.PlanningDeps

/** Program routes inside the Kraft tab's graph. */
object ProgramRoute {
    const val LIST = "programs"
    private const val DETAIL = "programs/program"
    const val ID = "id"

    fun detail(id: String) = "$DETAIL/$id"

    internal const val DETAIL_PATTERN = "$DETAIL/{$ID}"
}

/** The Kraft start screen's way into the programs. */
@Composable
fun ProgramEntry(nav: NavHostController) {
    OutlinedButton(
        onClick = { nav.navigate(ProgramRoute.LIST) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(stringResource(R.string.programs_title)) }
}

/** The program list and one program with its start flow. */
fun NavGraphBuilder.programRoutes(
    nav: NavHostController,
    deps: PlanningDeps,
    starter: PlanStarter,
    loadExercise: suspend (String) -> Exercise? = { null },
) {
    composable(ProgramRoute.LIST) {
        val model = viewModel { ProgramListViewModel(deps.api, deps.locale, deps.onUnauthorized) }
        val state by model.state.collectAsStateWithLifecycle()
        // Back from a start: the new run shows.
        LaunchedEffect(Unit) { model.load() }
        ProgramListScreen(
            state = state,
            onOpen = { nav.navigate(ProgramRoute.detail(it.id)) },
            onToday = { model.todaysWorkout { plan -> starter.start(nav, plan) } },
            onDismissFailure = model::dismissFailure,
            onBack = { nav.popBackStack() },
        )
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
