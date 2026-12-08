package dev.stammkneipe.makarra.ui.exercises

import org.junit.Test
import kotlin.test.assertEquals

/** #154 acceptance: a fixture list filters by query, on the device, over `displayName`, case-insensitive. */
class ExerciseSearchTest {
    private val fixtures =
        listOf(
            exercise("bench", "Bankdrücken"),
            exercise("incline", "Schrägbankdrücken"),
            exercise("squat", "Kniebeuge"),
            exercise("old", "Alte Bankübung", userId = "u1", archivedAt = "2026-11-01T00:00:00Z"),
        )

    @Test
    fun aQueryKeepsTheRowsWhoseNameContainsIt() {
        assertEquals(listOf("bench", "incline", "old"), filterExercises(fixtures, "bank").map { it.id })
    }

    @Test
    fun caseAndSurroundingSpacesDoNotMatter() {
        assertEquals(listOf("squat"), filterExercises(fixtures, "  KNIEBEUGE ").map { it.id })
    }

    @Test
    fun aBlankQueryKeepsEveryRow() {
        assertEquals(fixtures, filterExercises(fixtures, " "))
    }

    @Test
    fun noMatchIsEmpty() {
        assertEquals(emptyList(), filterExercises(fixtures, "Rudern"))
    }

    @Test
    fun thePickerHidesArchivedOwnExercisesOnly() {
        assertEquals(listOf("bench", "incline", "squat"), pickable(fixtures).map { it.id })
    }
}
