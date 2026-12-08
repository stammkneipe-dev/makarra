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

/** Routes inside the Kraft tab's graph. */
object TrainingRoute {
    const val PICK = "training/pick"
}

/** The Kraft tab: the live workout, and the exercise picker it opens as a route below it. */
fun kraftTab(
    model: LiveWorkoutViewModel,
    today: () -> CalendarDate,
    loadExercises: suspend () -> List<Exercise>,
): TabContent =
    TabContent(
        start = { nav -> KraftScreen(model, today, onAddExercise = { nav.navigate(TrainingRoute.PICK) }) },
        routes = { nav ->
            composable(TrainingRoute.PICK) {
                PickExerciseScreen(
                    load = loadExercises,
                    onPick = { exercise ->
                        model.addExercise(exercise)
                        nav.popBackStack()
                    },
                    onBack = { nav.popBackStack() },
                )
            }
        },
    )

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
