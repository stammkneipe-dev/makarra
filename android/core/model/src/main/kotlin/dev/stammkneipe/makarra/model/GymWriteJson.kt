package dev.stammkneipe.makarra.model

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

private val wire = Json { encodeDefaults = true }
private val equipmentIds = ListSerializer(EquipmentId.serializer())
private val coarse = ListSerializer(ExerciseEquipment.serializer())
private val weightRows = ListSerializer(GymWeights.serializer())
private val strings = ListSerializer(kotlinx.serialization.serializer<String>())

/**
 * The gym write body. Null lists are omitted, so a weights save does not wipe equipment.
 * `equipment_detail` wins and the coarse list is left out; the Worker derives it (ADR-038).
 */
fun GymWrite.toJson(): JsonObject =
    buildJsonObject {
        put("name", name)
        val detail = equipmentDetail
        if (detail != null) {
            put("equipment_detail", wire.encodeToJsonElement(equipmentIds, canonicalEquipment(detail)))
        } else {
            equipment?.let { put("equipment", wire.encodeToJsonElement(coarse, it)) }
        }
        weights?.let { put("weights", wire.encodeToJsonElement(weightRows, it)) }
        exerciseAllow?.let { put("exercise_allow", wire.encodeToJsonElement(strings, it)) }
        exerciseDeny?.let { put("exercise_deny", wire.encodeToJsonElement(strings, it)) }
    }
