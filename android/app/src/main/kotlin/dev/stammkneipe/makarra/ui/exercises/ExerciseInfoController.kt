package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import dev.stammkneipe.makarra.model.Exercise
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Loads one full exercise row on demand and shows it in [ExerciseInfoDialog]; dismissed resets it. */
@Stable
class ExerciseInfoController internal constructor(
    private val scope: CoroutineScope,
    private val load: suspend (String) -> Exercise?,
) {
    var isOpen by mutableStateOf(false)
        private set
    var exercise by mutableStateOf<Exercise?>(null)
        private set
    var loading by mutableStateOf(false)
        private set

    fun show(id: String) {
        isOpen = true
        exercise = null
        loading = true
        scope.launch {
            exercise = load(id)
            loading = false
        }
    }

    fun dismiss() {
        isOpen = false
        exercise = null
        loading = false
    }
}

@Composable
fun rememberExerciseInfoController(load: suspend (String) -> Exercise?): ExerciseInfoController {
    val scope = rememberCoroutineScope()
    val currentLoad = rememberUpdatedState(load)
    return remember(scope) { ExerciseInfoController(scope) { id -> currentLoad.value(id) } }
}

@Composable
fun ExerciseInfoHost(controller: ExerciseInfoController) {
    if (controller.isOpen) {
        ExerciseInfoDialog(controller.exercise, controller.loading, controller::dismiss)
    }
}
