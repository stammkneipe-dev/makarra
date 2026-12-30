package dev.stammkneipe.makarra.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.stammkneipe.makarra.appLocale
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseRules
import dev.stammkneipe.makarra.model.Gym
import java.util.Locale

@Composable
internal fun WeightsRoute(
    gym: Gym,
    deps: SettingsDeps,
    onEquipment: () -> Unit,
    onBack: () -> Unit,
) {
    val exercises by produceState(emptyList<Exercise>()) { value = catalog(deps) }
    StudioWeightsScreen(
        gym,
        exercises,
        onSave = { rows -> deps.gyms.saveWeights(gym.id, gym.name, rows) },
        onEquipment = onEquipment,
        onBack = onBack,
    )
}

@Composable
internal fun RulesRoute(
    gym: Gym,
    deps: SettingsDeps,
    onBack: () -> Unit,
) {
    val exercises by produceState(emptyList<Exercise>()) { value = catalog(deps) }
    val rules = ExerciseRules(gym.exerciseAllow, gym.exerciseDeny)
    StudioRulesScreen(
        rules,
        exercises,
        onSave = { next -> deps.gyms.saveRules(gym.id, gym.name, next) },
        onBack = onBack,
    )
}

/** Unfiltered catalog: allow/deny and per-exercise weights must see every exercise. */
private suspend fun catalog(deps: SettingsDeps): List<Exercise> =
    try {
        deps.api.exercises(appLocale(Locale.getDefault()))
    } catch (ignored: dev.stammkneipe.makarra.model.ApiFailure) {
        emptyList()
    }
