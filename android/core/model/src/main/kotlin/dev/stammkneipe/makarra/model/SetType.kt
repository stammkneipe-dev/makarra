package dev.stammkneipe.makarra.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * How a work set was performed (issue #288), mirroring `SetType` in `src/types.ts`. A newer server may
 * add values; [SetTypeSerializer] reads an unknown one as [Normal], like iOS `SetType(raw:)`.
 */
@Serializable(with = SetTypeSerializer::class)
enum class SetType(
    val wire: String,
) {
    Normal("normal"),
    Drop("drop"),
    Failure("failure"),
    RestPause("rest_pause"),
}

object SetTypeSerializer : KSerializer<SetType> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("SetType", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): SetType {
        val raw = decoder.decodeString()
        return SetType.entries.firstOrNull { it.wire == raw } ?: SetType.Normal
    }

    override fun serialize(
        encoder: Encoder,
        value: SetType,
    ) = encoder.encodeString(value.wire)
}
