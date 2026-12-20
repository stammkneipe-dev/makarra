package dev.stammkneipe.makarra.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR-038: old gym payloads still decode, unknown ids are skipped, saves send equipment_detail. */
class GymEquipmentTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun oldPayloadKeepsCoarseEquipmentAndEmptyDetail() {
        val gym = json.decodeFromString(Gym.serializer(), OLD_GYM)

        assertEquals(listOf(ExerciseEquipment.Barbell, ExerciseEquipment.Dumbbell), gym.equipment)
        assertEquals(emptyList(), gym.equipmentDetail)
        assertEquals(emptyList(), gym.weights)
        assertEquals(emptyList(), gym.exerciseAllow)
        assertEquals(emptyList(), gym.exerciseDeny)
    }

    @Test
    fun newPayloadSkipsUnknownIds() {
        val gym = json.decodeFromString(Gym.serializer(), NEW_GYM)

        assertEquals(listOf(EquipmentId.Dumbbells, EquipmentId.LatPulldown), gym.equipmentDetail)
        assertEquals(1, gym.weights.size)
        assertEquals(EquipmentId.Dumbbells, gym.weights.single().equipment)
        assertEquals(listOf("curl"), gym.exerciseAllow)
        assertEquals(listOf("press"), gym.exerciseDeny)
    }

    @Test
    fun rangeDefaultsMatchTheStudioEditor() {
        val bells = EquipmentId.Dumbbells.defaultRanges()
        assertEquals(listOf(WeightRange(1.0, 10.0, 1.0), WeightRange(10.0, 50.0, 2.5)), bells)
        assertEquals(listOf(WeightRange(4.0, 32.0, 4.0)), EquipmentId.Kettlebells.defaultRanges())
        assertEquals(listOf(WeightRange(5.0, 100.0, 5.0)), EquipmentId.Cable.defaultRanges())
        assertEquals(listOf(WeightRange(5.0, 100.0, 5.0)), EquipmentId.LegPress.defaultRanges())
        assertFalse(EquipmentId.Barbell.takesRanges())
        assertFalse(EquipmentId.FlatBench.takesRanges())
        assertTrue(EquipmentId.LatPulldown.takesRanges())
    }

    @Test
    fun detailSaveOmitsCoarseEquipment() {
        val body = GymWrite("Studio", equipmentDetail = listOf(EquipmentId.Kettlebells, EquipmentId.Dumbbells)).toJson()

        val ids = body.getValue("equipment_detail").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("dumbbells", "kettlebells"), ids)
        assertNull(body["equipment"])
        assertEquals("Studio", body.getValue("name").jsonPrimitive.content)
    }

    @Test
    fun weightsAndRulesSaveOnlyThoseLists() {
        val ranges = listOf(WeightRange(4.0, 32.0, 4.0))
        val body =
            GymWrite(
                "Studio",
                weights = listOf(GymWeights(EquipmentId.Kettlebells, null, ranges)),
                exerciseAllow = listOf("curl"),
                exerciseDeny = listOf("press"),
            ).toJson()

        assertNull(body["equipment"])
        assertNull(body["equipment_detail"])
        val equipment =
            body
                .getValue("weights")
                .jsonArray
                .single()
                .jsonObject
                .getValue("equipment")
        assertEquals("kettlebells", equipment.jsonPrimitive.content)
        assertEquals(listOf("curl"), body.getValue("exercise_allow").jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("press"), body.getValue("exercise_deny").jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun allowAndDenyNeverOverlap() {
        val rules = ExerciseRules(listOf("curl"), listOf("press")).deny("curl").allow("press")

        assertEquals(listOf("press"), rules.allow)
        assertEquals(listOf("curl"), rules.deny)
        assertEquals(ExerciseRules(emptyList(), emptyList()), rules.remove("curl").remove("press"))
    }

    @Test
    fun gymScopeIsActiveOnlyWhenAGymIsOn() {
        assertEquals("active", gymScope(hasActiveGym = true))
        assertNull(gymScope(hasActiveGym = true, onlyMine = false))
        assertNull(gymScope(hasActiveGym = false))
    }

    private companion object {
        val OLD_GYM =
            """
            {"id":"g1","name":"Home","equipment":["barbell","rope","dumbbell"],"active":true,"created_at":"2026-12-15T10:00:00Z"}
            """.trimIndent()
        val NEW_GYM =
            """
            {
              "id":"g1","name":"Studio","equipment":["dumbbell","cable"],"active":true,
              "created_at":"2026-12-15T10:00:00Z",
              "equipment_detail":["dumbbells","future_rack","lat_pulldown"],
              "weights":[
                {"equipment":"dumbbells","exercise_id":null,"ranges":[{"min_kg":1,"max_kg":10,"step_kg":1}]},
                {"equipment":"future_stack","exercise_id":null,"ranges":[{"min_kg":5,"max_kg":20,"step_kg":5}]}
              ],
              "exercise_allow":["curl"],
              "exercise_deny":["press"]
            }
            """.trimIndent()
    }
}
