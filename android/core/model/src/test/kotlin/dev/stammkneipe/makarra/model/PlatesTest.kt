package dev.stammkneipe.makarra.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The shared vectors (ADR-029): `data/plates-vectors.json`, the same file TS and Swift read. */
class PlatesTest {
    @Test
    fun sharedVectors() {
        val root = Json.parseToJsonElement(vectorsFile().readText()).jsonObject
        val vectors = root.getValue("vectors").jsonArray
        assertTrue(vectors.isNotEmpty())
        for (element in vectors) {
            val vector = element.jsonObject
            val name = vector.getValue("name").jsonPrimitive.content
            val result =
                Plates.perSide(
                    targetKg = vector.getValue("targetKg").jsonPrimitive.double,
                    barKg = vector.getValue("barKg").jsonPrimitive.double,
                    enabledPlates = vector.getValue("enabledPlates").jsonArray.map { it.jsonPrimitive.double },
                )
            assertEquals(expected(vector.getValue("expected").jsonObject), result, "vector $name")
        }
    }

    @Test
    fun catalogBarbellPlanCarriesEquipmentToDraft() {
        val exercise =
            PlanExercise(
                "pe1",
                "barbell-bench-press-medium-grip",
                "Barbell Bench Press",
                null,
                "Bankdrücken",
                ExerciseMeasure.Reps,
                1,
                null,
                null,
                emptyList(),
                listOf(PlanSet("ps1", 1, 8, 60.0, 120, null, null, null, false)),
                ExerciseEquipment.Barbell,
            )
        val plan =
            Plan(
                "p1",
                null,
                CalendarDate("2026-12-14"),
                "Push",
                null,
                PlanStatus.Planned,
                null,
                listOf(exercise),
                "2026-12-14T00:00:00Z",
                "2026-12-14T00:00:00Z",
            )
        val draft =
            DefaultWorkoutReducer().fromPlan(
                plan,
                CalendarDate("2026-12-14"),
                "req-1",
                java.time.Instant.parse("2026-12-14T10:00:00Z"),
            )
        assertEquals(ExerciseEquipment.Barbell, draft.exercises.single().equipment)
    }

    @Test
    fun colorOverridesFallBackToStandard() {
        val settings = PlateSettings(plateColors = mapOf("25" to "blue", "10" to "pink", "7" to "red"))
        assertEquals(PlateColorKey.Blue, settings.colorKeyFor(25.0))
        assertEquals(PlateColorKey.Green, settings.colorKeyFor(10.0))
        assertEquals(PlateColorKey.Red, settings.colorKeyFor(2.5))
        assertEquals(PlateColorKey.Silver, settings.colorKeyFor(1.25))
        val reset = settings.withColor(25.0, null).copy(plateColors = emptyMap())
        assertEquals(PlateColorKey.Red, reset.colorKeyFor(25.0))
        assertTrue(PlateSettings().plateColors.isEmpty())
    }

    @Test
    fun profileWithoutPlateKeysUsesDefaults() {
        val profile =
            Json.decodeFromString<Profile>(
                """{"display_name":"A","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}""",
            )
        assertEquals(PlateSettings(), profile.plateSettings())
    }

    private fun expected(json: kotlinx.serialization.json.JsonObject): Plates.PerSide {
        val perSide =
            json["perSide"]?.jsonArray?.map { it.jsonPrimitive.double } ?: emptyList()
        return when (json.getValue("kind").jsonPrimitive.content) {
            "exact" -> Plates.PerSide.Exact(perSide)
            "nearest" ->
                Plates.PerSide.Nearest(
                    perSide,
                    json.getValue("loadKg").jsonPrimitive.double,
                    json.getValue("deltaKg").jsonPrimitive.double,
                )
            "belowBar" -> Plates.PerSide.BelowBar
            else -> Plates.PerSide.NoPlates
        }
    }

    private fun vectorsFile(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "data/plates-vectors.json")
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("plates-vectors.json not found above ${File("").absolutePath}")
    }
}
