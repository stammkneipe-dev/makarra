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
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.ExercisePicker
import dev.stammkneipe.makarra.ui.planning.PlanStarter
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.planningRoutes
import dev.stammkneipe.makarra.ui.programs.programRoutes
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.stats.statsRoutes

/**
 * What the live workout reads: the cached catalog and the server's ranked swap suggestions.
 * Tests and previews use the empty default.
 */
data class ExerciseSources(
    val load: suspend () -> List<Exercise> = { emptyList() },
    val similar: suspend (String) -> List<Exercise> = { emptyList() },
)

/** Routes inside the Kraft tab's graph. */
object TrainingRoute {
    const val PICK = "training/pick"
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
        start = { nav ->
            KraftScreen(
                model,
                today,
                onAddExercise = { nav.navigate(TrainingRoute.PICK) },
                sources = sources,
                idle = { onStartFree ->
                    KraftOverview(nav, planning, stats, starter, onStartFree)
                },
            )
        },
        routes = { nav ->
            composable(TrainingRoute.PICK) {
                PickExerciseScreen(
                    load = sources.load,
                    onPick = { exercise ->
                        model.addExercise(exercise)
                        nav.popBackStack()
                    },
                    onBack = { nav.popBackStack() },
                )
            }
            planning?.let { deps ->
                planningRoutes(nav, deps, starter, sources.load)
                programRoutes(nav, deps, starter)
            }
            stats?.let { statsRoutes(nav, it) }
        },
    )
}

/** #154's [ExercisePicker] without bike exercises: a bike ride is a session of its own, not a set. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun PickExerciseScreen(
    load: suspend () -> List<Exercise>,
    onPick: (Exercise) -> Unit,
    onBack: () -> Unit,
) {
    val exercises by produceState(emptyList<Exercise>(), load) {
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
    ) { padding -> ExercisePicker(exercises, onPick, Modifier.padding(padding).fillMaxSize()) }
}
