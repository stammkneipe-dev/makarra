package dev.stammkneipe.makarra.ui.exercises

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #154 acceptance plus the 0.3.9 feedback: search on the device over the shown, English and German
 * names, so a German app finds "Unterarmstütz" with "plank".
 */
class ExerciseSearchTest {
    private val fixtures =
        listOf(
            exercise("bench", "Bankdrücken").copy(name = "Barbell Bench Press - Medium Grip"),
            exercise("incline", "Schrägbankdrücken").copy(name = "Incline Barbell Bench Press"),
            exercise("squat", "Kniebeuge").copy(name = "Barbell Squat"),
            exercise("plank", "Unterarmstütz").copy(name = "Plank", nameDe = "Unterarmstütz"),
            exercise("old", "Alte Bankübung", userId = "u1", archivedAt = "2026-11-01T00:00:00Z"),
        )

    private fun ids(query: String) = filterExercises(fixtures, query).map { it.id }

    @Test
    fun aQueryKeepsTheRowsWhoseNameContainsIt() {
        assertEquals(listOf("bench", "incline", "old"), ids("bank"))
    }

    @Test
    fun caseAndSurroundingSpacesDoNotMatter() {
        assertEquals(listOf("squat"), ids("  KNIEBEUGE "))
    }

    @Test
    fun englishFindsTheGermanDisplayName() {
        assertEquals(listOf("plank"), ids("plank"))
        assertEquals(listOf("bench"), ids("medium grip"))
        assertEquals(listOf("squat"), ids("barbell squat"))
        assertEquals(listOf("plank"), ids("Unterarmstütz"))
        assertEquals(listOf("plank"), ids("unterarmstutz"))
    }

    @Test
    fun everyWordMaySitAnywhereAndInsideACompound() {
        assertEquals(listOf("bench", "incline"), ids("drücken bank"))
        assertEquals(listOf("bench", "incline"), ids("bankdruecken"))
        assertEquals(listOf("incline"), ids("bank schräg"))
    }

    @Test
    fun accentsAndPunctuationAreIgnored() {
        val spanish = exercise("spanish", "Sentadilla búlgara").copy(name = "Bulgarian Split Squat")
        assertEquals(listOf("spanish"), filterExercises(listOf(spanish), "sentadilla bulgara").map { it.id })
        assertEquals(listOf("plank"), ids("Unterarmstütz?"))
    }

    @Test
    fun aBlankQueryKeepsEveryRow() {
        assertEquals(fixtures, filterExercises(fixtures, " "))
    }

    @Test
    fun noMatchIsEmpty() {
        assertEquals(emptyList(), ids("Rudern"))
    }

    @Test
    fun anExactNameInAnyLanguageBlocksTheCreateOffer() {
        val plank = fixtures.first { it.id == "plank" }
        assertTrue(plank.hasName("plank"))
        assertTrue(plank.hasName("Unterarmstütz"))
        assertTrue(plank.hasName("unterarmstutz"))
        assertFalse(plank.hasName("Unterarm"))
    }

    @Test
    fun thePickerHidesArchivedOwnExercisesOnly() {
        assertEquals(listOf("bench", "incline", "squat", "plank"), pickable(fixtures).map { it.id })
    }
}
