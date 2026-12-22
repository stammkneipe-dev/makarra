package dev.stammkneipe.makarra.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** #363 and #436: OR inside a category, AND across, explicit bodyweight only. */
class ExerciseFiltersTest {
    private fun exercise(
        id: String,
        equipment: ExerciseEquipment?,
        muscles: List<Muscle> = emptyList(),
        muscleGroup: String = "legs",
        equipmentFree: Boolean? = false,
    ) = Exercise(
        id = id,
        userId = null,
        name = id,
        muscleGroup = muscleGroup,
        kind = ExerciseKind.Strength,
        videoUrl = null,
        nameDe = null,
        instructions = emptyList(),
        instructionsDe = emptyList(),
        displayName = id,
        displayInstructions = emptyList(),
        imageCount = 0,
        createdAt = "2026-01-01T00:00:00Z",
        muscles = muscles.map { ExerciseMuscle(it, MuscleRole.Primary) },
        equipment = equipment,
        notes = null,
        archivedAt = null,
        equipmentFree = equipmentFree,
    )

    @Test
    fun emptyFiltersKeepEverything() {
        val rows = listOf(exercise("a", null), exercise("b", ExerciseEquipment.Dumbbell))
        assertEquals(rows, rows.filteredBy(ExerciseFilters()))
        assertTrue(ExerciseFilters().isEmpty)
    }

    @Test
    fun noEquipmentMatchesOnlyExplicitEquipmentFreeTrue() {
        val rows =
            listOf(
                exercise("free", ExerciseEquipment.Bodyweight, equipmentFree = true),
                exercise("needs-bar", ExerciseEquipment.Bodyweight, equipmentFree = false),
                exercise("no-field", ExerciseEquipment.Bodyweight, equipmentFree = null),
                exercise("legacy-bodyweight-null", ExerciseEquipment.Bodyweight, equipmentFree = null),
                exercise("missing", null, equipmentFree = null),
                exercise("bell", ExerciseEquipment.Dumbbell, equipmentFree = false),
                exercise("unknown", ExerciseEquipment.Other, equipmentFree = null),
            )
        val filters = ExerciseFilters(equipment = setOf(ExerciseFilters.EquipmentFree))

        assertEquals(listOf("free"), rows.filteredBy(filters).map { it.id })
        assertTrue(rows.hasEquipmentFreeData)
        assertFalse(rows.filter { it.equipmentFree == null }.hasEquipmentFreeData)
    }

    @Test
    fun equipmentAndMusclesAreOrWithinCategory() {
        val rows =
            listOf(
                exercise("bench", ExerciseEquipment.Barbell, listOf(Muscle.Chest)),
                exercise("curl", ExerciseEquipment.Dumbbell, listOf(Muscle.Biceps)),
                exercise("pushup", ExerciseEquipment.Bodyweight, listOf(Muscle.Chest)),
                exercise("row", ExerciseEquipment.Cable, listOf(Muscle.Back)),
            )

        val equipment = ExerciseFilters(equipment = setOf(ExerciseEquipment.Barbell, ExerciseEquipment.Dumbbell))
        assertEquals(listOf("bench", "curl"), rows.filteredBy(equipment).map { it.id })

        val muscles = ExerciseFilters(muscles = setOf(Muscle.Chest, Muscle.Back))
        assertEquals(listOf("bench", "pushup", "row"), rows.filteredBy(muscles).map { it.id })
    }

    @Test
    fun categoriesCombineWithAnd() {
        val rows =
            listOf(
                exercise("bench", ExerciseEquipment.Barbell, listOf(Muscle.Chest)),
                exercise("pushup", ExerciseEquipment.Bodyweight, listOf(Muscle.Chest), equipmentFree = true),
                exercise("dip", ExerciseEquipment.Bodyweight, listOf(Muscle.Triceps), equipmentFree = true),
            )
        val filters =
            ExerciseFilters(
                equipment = setOf(ExerciseEquipment.Bodyweight),
                muscles = setOf(Muscle.Chest),
            )

        assertEquals(listOf("pushup"), rows.filteredBy(filters).map { it.id })
    }

    @Test
    fun muscleGroupFallsBackForOldRowsWithoutMuscles() {
        val legacy = exercise("legacy", ExerciseEquipment.Bodyweight, muscleGroup = "chest")
        val filters = ExerciseFilters(muscles = setOf(Muscle.Chest))

        assertEquals(listOf(legacy), listOf(legacy).filteredBy(filters))
    }

    @Test
    fun togglesAndTheTemporaryHomeShortcut() {
        val base = ExerciseFilters()
        assertFalse(base.toggleEquipment(ExerciseEquipment.Dumbbell).isEmpty)
        assertEquals(
            ExerciseFilters(),
            base.toggleEquipment(ExerciseEquipment.Dumbbell).toggleEquipment(ExerciseEquipment.Dumbbell),
        )

        val home = base.toggleEquipment(ExerciseEquipment.Dumbbell).toggleHome()
        assertEquals(setOf(ExerciseEquipment.Bodyweight), home.equipment)
        assertEquals(ExerciseFilters(), home.toggleHome())
        assertEquals(setOf(Muscle.Back), base.toggleMuscle(Muscle.Back).muscles)
    }
}
