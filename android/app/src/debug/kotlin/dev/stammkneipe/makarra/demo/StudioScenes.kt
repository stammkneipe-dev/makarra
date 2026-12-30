package dev.stammkneipe.makarra.demo

import androidx.compose.runtime.Composable
import dev.stammkneipe.makarra.model.EquipmentId
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseRules
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.GymWeights
import dev.stammkneipe.makarra.model.defaultRanges
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.settings.StudioEquipmentScreen
import dev.stammkneipe.makarra.ui.settings.StudioRulesScreen
import dev.stammkneipe.makarra.ui.settings.StudioWeightsScreen

/** Debug scenes for the Studio screens. No network. */
internal object StudioScenes {
    const val EQUIPMENT = "studio-equipment"
    const val WEIGHTS = "studio-weights"
    const val RULES = "studio-rules"
    val all = setOf(EQUIPMENT, WEIGHTS, RULES)
}

@Composable
internal fun StudioScene(scene: String) {
    when (scene) {
        StudioScenes.EQUIPMENT -> EquipmentDemo()
        StudioScenes.WEIGHTS -> WeightsDemo()
        else -> RulesDemo()
    }
}

@Composable
private fun EquipmentDemo() {
    StudioEquipmentScreen(
        initial = listOf(EquipmentId.Dumbbells, EquipmentId.LatPulldown, EquipmentId.FlatBench),
        onSave = { Call.Ok(Unit) },
        onBack = {},
    )
}

@Composable
private fun WeightsDemo() {
    val detail = listOf(EquipmentId.Dumbbells, EquipmentId.Kettlebells, EquipmentId.Cable, EquipmentId.Barbell)
    val saved = listOf(GymWeights(EquipmentId.Dumbbells, null, EquipmentId.Dumbbells.defaultRanges()))
    val gym = Gym("demo", "Studio", emptyList(), true, "2026-01-01", detail, saved)
    StudioWeightsScreen(gym, demoExercises(), onSave = { Call.Ok(Unit) }, onEquipment = {}, onBack = {})
}

@Composable
private fun RulesDemo() {
    StudioRulesScreen(
        ExerciseRules(listOf("curl"), listOf("press")),
        demoExercises(),
        onSave = { Call.Ok(Unit) },
        onBack = {},
    )
}

private fun demoExercises(): List<Exercise> =
    listOf(
        demoExercise("curl", "Kurzhantel-Curl"),
        demoExercise("press", "Bankdrücken"),
    )

private fun demoExercise(
    id: String,
    name: String,
) = Exercise(
    id = id,
    userId = null,
    name = name,
    muscleGroup = "chest",
    kind = ExerciseKind.Strength,
    videoUrl = null,
    nameDe = name,
    instructions = emptyList(),
    instructionsDe = emptyList(),
    displayName = name,
    displayInstructions = emptyList(),
    imageCount = 0,
    createdAt = "2026-01-01T00:00:00Z",
    muscles = emptyList(),
    equipment = null,
    notes = null,
    archivedAt = null,
)
