package dev.stammkneipe.makarra.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import dev.stammkneipe.makarra.appLocale
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseRules
import dev.stammkneipe.makarra.model.Gym
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
internal fun WeightsRoute(
    gym: Gym,
    deps: SettingsDeps,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val exercises by produceState(emptyList<Exercise>()) { value = catalog(deps) }
    StudioWeightsScreen(gym.equipmentDetail, gym.weights, exercises, onSave = { rows ->
        scope.launch {
            deps.gyms.saveWeights(gym.id, gym.name, rows)
            onBack()
        }
    }, onBack = onBack)
}

@Composable
internal fun RulesRoute(
    gym: Gym,
    deps: SettingsDeps,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val exercises by produceState(emptyList<Exercise>()) { value = catalog(deps) }
    val rules = ExerciseRules(gym.exerciseAllow, gym.exerciseDeny)
    StudioRulesScreen(rules, exercises, onSave = { next ->
        scope.launch {
            deps.gyms.saveRules(gym.id, gym.name, next)
            onBack()
        }
    }, onBack = onBack)
}

/** Unfiltered catalog: allow/deny and per-exercise weights must see every exercise. */
private suspend fun catalog(deps: SettingsDeps): List<Exercise> =
    try {
        deps.api.exercises(appLocale(Locale.getDefault()))
    } catch (ignored: dev.stammkneipe.makarra.model.ApiFailure) {
        emptyList()
    }
