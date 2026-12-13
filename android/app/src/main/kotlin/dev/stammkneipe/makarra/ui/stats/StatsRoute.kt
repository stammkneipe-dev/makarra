package dev.stammkneipe.makarra.ui.stats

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

/** Stats routes inside the Kraft tab's graph. */
object StatsRoute {
    const val OVERVIEW = "stats"
    private const val EXERCISE = "stats/exercise"
    const val ID = "id"

    fun exercise(id: String) = "$EXERCISE/$id"

    internal const val EXERCISE_PATTERN = "$EXERCISE/{$ID}"
}

/** The Kraft start screen's way into the stats. */
@Composable
fun StatsEntry(nav: NavHostController) {
    OutlinedButton(
        onClick = { nav.navigate(StatsRoute.OVERVIEW) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(stringResource(R.string.stats_title)) }
}

fun NavGraphBuilder.statsRoutes(
    nav: NavHostController,
    deps: StatsDeps,
) {
    composable(StatsRoute.OVERVIEW) {
        val model = viewModel { KraftStatsViewModel(deps.api, deps.onUnauthorized, deps.onWeeks, deps.widgets) }
        val state by model.state.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { model.load() }
        KraftStatsScreen(
            state = state,
            onOpen = { nav.navigate(StatsRoute.exercise(it.exerciseId)) },
            onBack = { nav.popBackStack() },
        )
    }
    composable(StatsRoute.EXERCISE_PATTERN) { entry ->
        val id = entry.arguments?.getString(StatsRoute.ID).orEmpty()
        val model = viewModel { ExerciseStatsViewModel(id, deps.api, deps.onUnauthorized) }
        val state by model.state.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { model.load() }
        // An id the server does not know: back to the list (#164).
        LaunchedEffect(state) { if (state == ExerciseStatsState.Gone) nav.popBackStack() }
        ExerciseStatsScreen(state = state, onBack = { nav.popBackStack() })
    }
}
