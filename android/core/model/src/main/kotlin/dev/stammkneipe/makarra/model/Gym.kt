package dev.stammkneipe.makarra.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** One gym or home location and its equipment (#291), as `GET /api/gyms` returns it. */
@Serializable
data class Gym(
    val id: String,
    val name: String,
    @Serializable(with = KnownEquipmentList::class) val equipment: List<ExerciseEquipment>,
    /** The location the picker and swap suggestions prefer; at most one per user. */
    val active: Boolean,
    @SerialName("created_at") val createdAt: String,
    /** Detailed ids (ADR-038). Missing on an old payload, which still reads [equipment]. */
    @SerialName("equipment_detail")
    @Serializable(with = KnownEquipmentIdList::class)
    val equipmentDetail: List<EquipmentId> = emptyList(),
    @Serializable(with = KnownWeightsList::class) val weights: List<GymWeights> = emptyList(),
    @SerialName("exercise_allow") val exerciseAllow: List<String> = emptyList(),
    @SerialName("exercise_deny") val exerciseDeny: List<String> = emptyList(),
)

@Serializable
data class GymList(
    val gyms: List<Gym>,
)

/** `POST /api/gyms` and the fields of `PATCH /api/gyms/{id}`. */
@Serializable
data class GymWrite(
    val name: String,
    /** Coarse list for an old write. Null omits it; [equipmentDetail] wins when set. */
    val equipment: List<ExerciseEquipment>? = null,
    @SerialName("equipment_detail") val equipmentDetail: List<EquipmentId>? = null,
    val weights: List<GymWeights>? = null,
    @SerialName("exercise_allow") val exerciseAllow: List<String>? = null,
    @SerialName("exercise_deny") val exerciseDeny: List<String>? = null,
)

/** Equipment values this build knows; one a newer server adds is skipped, like a muscle. */
@OptIn(ExperimentalSerializationApi::class)
object KnownEquipmentList : KSerializer<List<ExerciseEquipment>> {
    private val element = ExerciseEquipment.serializer()

    override val descriptor: SerialDescriptor = ListSerializer(element).descriptor

    override fun deserialize(decoder: Decoder): List<ExerciseEquipment> {
        val known = mutableListOf<ExerciseEquipment>()
        val composite = decoder.beginStructure(descriptor)
        while (true) {
            val index = composite.decodeElementIndex(descriptor)
            if (index == CompositeDecoder.DECODE_DONE) break
            val raw = composite.decodeStringElement(descriptor, index)
            val elementIndex = element.descriptor.getElementIndex(raw)
            if (elementIndex != CompositeDecoder.UNKNOWN_NAME) known += ExerciseEquipment.entries[elementIndex]
        }
        composite.endStructure(descriptor)
        return known
    }

    override fun serialize(
        encoder: Encoder,
        value: List<ExerciseEquipment>,
    ) = ListSerializer(element).serialize(encoder, value)
}
