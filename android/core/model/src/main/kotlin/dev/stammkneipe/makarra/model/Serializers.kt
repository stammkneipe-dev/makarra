package dev.stammkneipe.makarra.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * A JSON list whose elements the server may extend: each element decodes on its own, and one that fails
 * with a [SerializationException] (an unknown enum value, a bad row) is dropped instead of failing the
 * document. The Android counterpart of iOS `KnownElements` (AGENTS.md, architecture rule 6).
 * A value that is not an array still fails. Encoding writes every element.
 */
class KnownElementsSerializer<T>(
    private val element: KSerializer<T>,
) : KSerializer<List<T>> {
    private val list = ListSerializer(element)

    override val descriptor: SerialDescriptor = list.descriptor

    override fun deserialize(decoder: Decoder): List<T> {
        val json = requireJson(decoder)
        val array = json.decodeJsonElement()
        if (array !is JsonArray) throw SerializationException("expected a JSON array, got $array")
        return array.mapNotNull { item ->
            try {
                json.json.decodeFromJsonElement(element, item)
            } catch (ignored: SerializationException) {
                null
            }
        }
    }

    override fun serialize(
        encoder: Encoder,
        value: List<T>,
    ) = list.serialize(encoder, value)
}

/** `measure` and `exercise_measure`: `time`, otherwise [ExerciseMeasure.Reps]. OpenAPI: "treat unknown as reps". */
object ExerciseMeasureSerializer : KSerializer<ExerciseMeasure> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("dev.stammkneipe.makarra.model.ExerciseMeasure", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): ExerciseMeasure =
        if (decoder.decodeString() == "time") ExerciseMeasure.Time else ExerciseMeasure.Reps

    override fun serialize(
        encoder: Encoder,
        value: ExerciseMeasure,
    ) = encoder.encodeString(
        when (value) {
            ExerciseMeasure.Reps -> "reps"
            ExerciseMeasure.Time -> "time"
        },
    )
}

/** `equipment`: a value this build does not know becomes null, so the exercise stays in the list. */
@OptIn(ExperimentalSerializationApi::class)
object UnknownEquipmentAsNull : KSerializer<ExerciseEquipment?> {
    private val known = ExerciseEquipment.serializer()

    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor(
            "dev.stammkneipe.makarra.model.ExerciseEquipmentOrNull",
            PrimitiveKind.STRING,
        ).nullable

    override fun deserialize(decoder: Decoder): ExerciseEquipment? {
        if (!decoder.decodeNotNullMark()) return decoder.decodeNull()
        val index = known.descriptor.getElementIndex(decoder.decodeString())
        return if (index == CompositeDecoder.UNKNOWN_NAME) null else ExerciseEquipment.entries[index]
    }

    override fun serialize(
        encoder: Encoder,
        value: ExerciseEquipment?,
    ) = if (value == null) encoder.encodeNull() else known.serialize(encoder, value)
}

/** `YYYY-MM-DD` on the wire. Decoding does not validate; [CalendarRules.parseCalendarDate] does. */
object CalendarDateSerializer : KSerializer<CalendarDate> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("dev.stammkneipe.makarra.model.CalendarDate", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): CalendarDate = CalendarDate(decoder.decodeString())

    override fun serialize(
        encoder: Encoder,
        value: CalendarDate,
    ) = encoder.encodeString(value.iso)
}

/**
 * An [Instant] as an ISO-8601 UTC string (`2026-12-08T18:00:00Z`). The draft stores these on the device;
 * the API sends its timestamps as plain strings and does not use this.
 */
object InstantSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("dev.stammkneipe.makarra.model.Instant", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): Instant {
        val text = decoder.decodeString()
        return try {
            Instant.parse(text)
        } catch (failure: DateTimeParseException) {
            throw SerializationException("not an ISO-8601 instant: $text", failure)
        }
    }

    override fun serialize(
        encoder: Encoder,
        value: Instant,
    ) = encoder.encodeString(value.toString())
}

/** One JSON object of a union tagged by [key], read once so each variant can decode the same fields. */
internal class Tagged(
    val tag: String,
    private val json: Json,
    private val body: JsonObject,
) {
    fun <T> decode(serializer: KSerializer<T>): T = json.decodeFromJsonElement(serializer, body)
}

internal fun decodeTagged(
    decoder: Decoder,
    key: String,
): Tagged {
    val json = requireJson(decoder)
    val body = requireObject(json.decodeJsonElement())
    val tag = body[key]
    if (tag !is JsonPrimitive || !tag.isString) throw SerializationException("missing string tag $key")
    return Tagged(tag.content, json.json, body)
}

/** Writes [value] as an object with the tag [key] = [tag] first, beside its own fields. */
internal fun <T> encodeTagged(
    encoder: Encoder,
    key: String,
    tag: String,
    serializer: KSerializer<T>,
    value: T,
) {
    val json = requireJson(encoder)
    val fields = requireObject(json.json.encodeToJsonElement(serializer, value))
    json.encodeJsonElement(JsonObject(mapOf(key to JsonPrimitive(tag)) + fields))
}

internal fun requireJson(decoder: Decoder): JsonDecoder {
    if (decoder !is JsonDecoder) throw SerializationException("Makarra models decode from JSON only")
    return decoder
}

internal fun requireJson(encoder: Encoder): JsonEncoder {
    if (encoder !is JsonEncoder) throw SerializationException("Makarra models encode to JSON only")
    return encoder
}

internal fun requireObject(element: JsonElement): JsonObject {
    if (element !is JsonObject) throw SerializationException("expected a JSON object, got $element")
    return element
}
