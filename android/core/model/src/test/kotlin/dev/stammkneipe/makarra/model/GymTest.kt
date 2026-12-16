package dev.stammkneipe.makarra.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Issue #291: a gym's equipment prefers the picker and swaps, and never hides an exercise. */
class GymTest {
    @Test
    fun unknownEquipmentIsSkipped() {
        val gym =
            Json.decodeFromString(
                Gym.serializer(),
                """
                {
                  "id": "g1",
                  "name": "Home",
                  "equipment": ["barbell", "rope", "dumbbell"],
                  "active": true,
                  "created_at": "2026-12-15T10:00:00Z"
                }
                """.trimIndent(),
            )

        assertEquals(listOf(ExerciseEquipment.Barbell, ExerciseEquipment.Dumbbell), gym.equipment)
        assertTrue(gym.active)
    }

    @Test
    fun equipmentNeedsTheGymList() {
        val barbell = catalogExercise(equipment = ExerciseEquipment.Barbell)

        // No active gym or no saved list: no preference.
        assertTrue(barbell.isAvailableAt(null))
        assertTrue(barbell.isAvailableAt(listOf(ExerciseEquipment.Barbell)))
        assertFalse(barbell.isAvailableAt(listOf(ExerciseEquipment.Dumbbell)))

        // Bodyweight needs nothing; unknown equipment is never ranked down.
        assertTrue(catalogExercise(equipment = ExerciseEquipment.Bodyweight).isAvailableAt(emptyList()))
        assertTrue(catalogExercise(equipment = null).isAvailableAt(emptyList()))
    }

    @Test
    fun rankingKeepsUnavailableExercisesAfterTheAvailableOnes() {
        val bar = catalogExercise(id = "bar", equipment = ExerciseEquipment.Barbell)
        val bell = catalogExercise(id = "bell", equipment = ExerciseEquipment.Dumbbell)

        assertEquals(
            listOf("bell", "bar"),
            listOf(bar, bell).rankedAt(listOf(ExerciseEquipment.Dumbbell)).map { it.id },
        )
        assertEquals(listOf("bar", "bell"), listOf(bar, bell).rankedAt(null).map { it.id })
    }
}
