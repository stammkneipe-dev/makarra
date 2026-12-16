package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Übungsdetails zeigen nur die ausgewählte App-Sprache und Englisch, nie andere Katalogsprachen. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "es-w411dp-h891dp")
class ExerciseDetailScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val exercise =
        Exercise(
            id = "barbell-squat",
            userId = null,
            name = "Barbell Squat",
            muscleGroup = "legs",
            kind = ExerciseKind.Strength,
            videoUrl = null,
            nameDe = "Kniebeuge mit Langhantel",
            instructions = listOf("Stand under the bar.", "Squat down."),
            instructionsDe = listOf("Stell dich unter die Stange.", "Geh in die Hocke."),
            displayName = "Sentadilla con barra",
            displayInstructions = listOf("Ponte bajo la barra.", "Baja en sentadilla."),
            imageCount = 0,
            createdAt = "2026-01-01T00:00:00Z",
            muscles = emptyList(),
            equipment = null,
            notes = null,
            archivedAt = null,
            measure = ExerciseMeasure.Reps,
        )

    @Test
    fun togglesBetweenSelectedLanguageAndEnglishOnly() {
        compose.setContent {
            MakarraTheme {
                ExerciseDetailScreen(ExerciseDetailState.Shown(exercise), {}, {}, {})
            }
        }

        compose.onNodeWithText("1. Ponte bajo la barra.").assertExists()
        compose.onNodeWithText("Español").assertExists()
        compose.onNodeWithText("English").performClick()
        compose.onNodeWithText("1. Stand under the bar.").assertExists()
        compose.onNodeWithText("Stell dich unter die Stange.").assertDoesNotExist()
    }
}
