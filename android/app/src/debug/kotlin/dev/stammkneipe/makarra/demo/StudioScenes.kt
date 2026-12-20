package dev.stammkneipe.makarra.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.stammkneipe.makarra.model.EquipmentId
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseRules
import dev.stammkneipe.makarra.model.GymWeights
import dev.stammkneipe.makarra.model.defaultRanges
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
    val selected = remember { mutableStateOf(setOf(EquipmentId.Dumbbells, EquipmentId.LatPulldown, EquipmentId.FlatBench)) }
    StudioEquipmentScreen(selected.value, onToggle = { id ->
        selected.value = if (id in selected.value) selected.value - id else selected.value + id
    }, onGroup = { _, _ -> }, onSave = {}, onBack = {})
}

@Composable
private fun WeightsDemo() {
    val detail = listOf(EquipmentId.Dumbbells, EquipmentId.Kettlebells, EquipmentId.Cable, EquipmentId.Barbell)
    val saved = listOf(GymWeights(EquipmentId.Dumbbells, null, EquipmentId.Dumbbells.defaultRanges()))
    StudioWeightsScreen(detail, saved, demoExercises(), onSave = {}, onBack = {})
}

@Composable
private fun RulesDemo() {
    StudioRulesScreen(
        ExerciseRules(listOf("curl"), listOf("press")),
        demoExercises(),
        onSave = {},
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
