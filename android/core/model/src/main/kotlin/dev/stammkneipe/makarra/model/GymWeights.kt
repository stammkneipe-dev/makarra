package dev.stammkneipe.makarra.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray

/** One step of available loads, in kg (ADR-038). */
@Serializable
data class WeightRange(
    @SerialName("min_kg") val minKg: Double,
    @SerialName("max_kg") val maxKg: Double,
    @SerialName("step_kg") val stepKg: Double,
)

/** Ranges for one equipment id; [exerciseId] set means they apply to that exercise only. */
@Serializable
data class GymWeights(
    val equipment: EquipmentId,
    @SerialName("exercise_id") val exerciseId: String? = null,
    val ranges: List<WeightRange>,
)

private const val DUMBBELL_SPLIT_KG = 10.0
private const val DUMBBELL_MAX_KG = 50.0
private const val DUMBBELL_FINE_KG = 1.0
private const val DUMBBELL_COARSE_KG = 2.5
private const val KETTLEBELL_MIN_KG = 4.0
private const val KETTLEBELL_MAX_KG = 32.0
private const val KETTLEBELL_STEP_KG = 4.0
private const val STACK_MIN_KG = 5.0
private const val STACK_MAX_KG = 100.0
private const val STACK_STEP_KG = 5.0

/** The ranges a new selection starts with. Barbells stay on the plates screen, so they have none. */
fun EquipmentId.defaultRanges(): List<WeightRange> =
    when (this) {
        EquipmentId.Dumbbells ->
            listOf(
                WeightRange(DUMBBELL_FINE_KG, DUMBBELL_SPLIT_KG, DUMBBELL_FINE_KG),
                WeightRange(DUMBBELL_SPLIT_KG, DUMBBELL_MAX_KG, DUMBBELL_COARSE_KG),
            )
        EquipmentId.Kettlebells -> listOf(WeightRange(KETTLEBELL_MIN_KG, KETTLEBELL_MAX_KG, KETTLEBELL_STEP_KG))
        EquipmentId.LatPulldown, EquipmentId.Cable, EquipmentId.CableCrossover, EquipmentId.CableRow,
        EquipmentId.Butterfly, EquipmentId.ReverseButterfly, EquipmentId.LegExtension, EquipmentId.LegCurl,
        EquipmentId.LegPress, EquipmentId.ChestPress, EquipmentId.SmithMachine, EquipmentId.OtherMachines,
        -> listOf(WeightRange(STACK_MIN_KG, STACK_MAX_KG, STACK_STEP_KG))
        else -> emptyList()
    }

/** True for dumbbells, kettlebells, cables and machines. Plates and benches are not edited here. */
fun EquipmentId.takesRanges(): Boolean = defaultRanges().isNotEmpty()

/**
 * Weight rows this build can read. An unknown equipment id, or a row that no longer decodes, is left out
 * so an older app keeps the rest (AGENTS.md, architecture 6).
 */
object KnownWeightsList : KSerializer<List<GymWeights>> {
    private val element = GymWeights.serializer()
    private val json = Json { ignoreUnknownKeys = true }

    override val descriptor: SerialDescriptor = ListSerializer(element).descriptor

    override fun deserialize(decoder: Decoder): List<GymWeights> {
        val array = (decoder as JsonDecoder).decodeJsonElement().jsonArray
        return array.mapNotNull { row ->
            try {
                json.decodeFromJsonElement(element, row)
            } catch (ignored: SerializationException) {
                null
            }
        }
    }

    override fun serialize(
        encoder: Encoder,
        value: List<GymWeights>,
    ) = ListSerializer(element).serialize(encoder, value)
}
