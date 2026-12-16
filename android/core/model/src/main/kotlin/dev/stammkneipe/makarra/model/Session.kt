package dev.stammkneipe.makarra.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Transient
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable
data class SetEntry(
    val id: String,
    @SerialName("set_number") val setNumber: Int,
    val reps: Int,
    @SerialName("weight_kg") val weightKg: Double,
    @SerialName("duration_s") val durationS: Int?,
    @SerialName("distance_m") val distanceM: Int?,
    val level: Int?,
    val warmup: Boolean,
    /** Set type and effort rating (issue #288); defaulted so an old server still decodes. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("set_type") val setType: SetType = SetType.Normal,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val rpe: Double? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val rir: Int? = null,
)

@Serializable
data class SessionExercise(
    val id: String,
    @SerialName("exercise_id") val exerciseId: String,
    @SerialName("exercise_name") val exerciseName: String,
    @SerialName("exercise_name_de") val exerciseNameDe: String?,
    @SerialName("exercise_display_name") val exerciseDisplayName: String,
    @SerialName("exercise_measure") val exerciseMeasure: ExerciseMeasure = ExerciseMeasure.Reps,
    val position: Int,
    val notes: String?,
    val superset: Int?,
    @SerialName("warmup_sets") val warmupSets: List<SetEntry>,
    val sets: List<SetEntry>,
    /** Barbell drives plate hints (ADR-029).
     *  Null when the snapshot has none or on old servers.
     *  Last, so positional callers keep compiling. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @Serializable(with = UnknownEquipmentAsNull::class)
    @SerialName("exercise_equipment")
    val exerciseEquipment: ExerciseEquipment? = null,
)

/** `client_request_id` is not required in OpenAPI: absent decodes as null. */
@Serializable
data class StrengthSession(
    val id: String,
    @SerialName("client_request_id") val clientRequestId: String? = null,
    @SerialName("performed_on") val performedOn: CalendarDate,
    val notes: String?,
    @Serializable(with = KnownElementsSerializer::class) val exercises: List<SessionExercise>,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class BikeSession(
    val id: String,
    @SerialName("client_request_id") val clientRequestId: String? = null,
    @SerialName("performed_on") val performedOn: CalendarDate,
    val notes: String?,
    @SerialName("duration_min") val durationMin: Int,
    @SerialName("distance_km") val distanceKm: Double? = null,
    val kcal: Int? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class SwimSession(
    val id: String,
    @SerialName("client_request_id") val clientRequestId: String? = null,
    @SerialName("performed_on") val performedOn: CalendarDate,
    val notes: String?,
    @SerialName("duration_min") val durationMin: Int,
    @SerialName("distance_m") val distanceM: Int?,
    @SerialName("pool_length_m") val poolLengthM: Int?,
    val kcal: Int?,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)

/** JSON is one flat object tagged by `type` (`strength`, `bike`, `swim`); see [SessionSerializer]. */
@Serializable(with = SessionSerializer::class)
sealed interface Session {
    val id: String
    val clientRequestId: String?
    val performedOn: CalendarDate
    val type: WorkoutType

    data class Strength(
        val session: StrengthSession,
    ) : Session {
        override val id: String
            get() = session.id
        override val clientRequestId: String?
            get() = session.clientRequestId
        override val performedOn: CalendarDate
            get() = session.performedOn
        override val type: WorkoutType
            get() = WorkoutType.Strength
    }

    data class Bike(
        val session: BikeSession,
    ) : Session {
        override val id: String
            get() = session.id
        override val clientRequestId: String?
            get() = session.clientRequestId
        override val performedOn: CalendarDate
            get() = session.performedOn
        override val type: WorkoutType
            get() = WorkoutType.Bike
    }

    data class Swim(
        val session: SwimSession,
    ) : Session {
        override val id: String
            get() = session.id
        override val clientRequestId: String?
            get() = session.clientRequestId
        override val performedOn: CalendarDate
            get() = session.performedOn
        override val type: WorkoutType
            get() = WorkoutType.Swim
    }
}

/**
 * The Kotlin variants wrap the per-type class, the JSON does not: the `type` tag sits beside the
 * session fields. An unknown `type` throws, so [KnownElementsSerializer] drops that list element.
 */
object SessionSerializer : KSerializer<Session> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("dev.stammkneipe.makarra.model.Session")

    override fun deserialize(decoder: Decoder): Session {
        val tagged = decodeTagged(decoder, "type")
        return when (tagged.tag) {
            "strength" -> Session.Strength(tagged.decode(StrengthSession.serializer()))
            "bike" -> Session.Bike(tagged.decode(BikeSession.serializer()))
            "swim" -> Session.Swim(tagged.decode(SwimSession.serializer()))
            else -> throw SerializationException("unknown session type ${tagged.tag}")
        }
    }

    override fun serialize(
        encoder: Encoder,
        value: Session,
    ) = when (value) {
        is Session.Strength -> encodeTagged(encoder, "type", "strength", StrengthSession.serializer(), value.session)
        is Session.Bike -> encodeTagged(encoder, "type", "bike", BikeSession.serializer(), value.session)
        is Session.Swim -> encodeTagged(encoder, "type", "swim", SwimSession.serializer(), value.session)
    }
}

/**
 * No `warmup` on the wire: the server's set body is a strict object and the array (`sets` or
 * `warmup_sets`) decides the role. [NewSessionExercise] restores [warmup] from the array on decode.
 * `duration_s` is not nullable on the server, so a rep set leaves the key out.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class NewSet(
    val reps: Int,
    @SerialName("weight_kg") val weightKg: Double,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("duration_s") val durationS: Int? = null,
    @SerialName("distance_m") val distanceM: Int?,
    val level: Int?,
    @Transient val warmup: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("set_type") val setType: SetType = SetType.Normal,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val rpe: Double? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val rir: Int? = null,
)

@Serializable
data class NewSessionExercise(
    @SerialName("exercise_id") val exerciseId: String,
    val notes: String?,
    val superset: Int?,
    @Serializable(with = WarmupSetsSerializer::class) @SerialName("warmup_sets") val warmupSets: List<NewSet>,
    @Serializable(with = WorkSetsSerializer::class) val sets: List<NewSet>,
)

/** `warmup_sets` of a new entry: every set in it is a warm-up. */
object WarmupSetsSerializer : KSerializer<List<NewSet>> by roleSets(warmup = true)

/** `sets` of a new entry: work sets only. */
object WorkSetsSerializer : KSerializer<List<NewSet>> by roleSets(warmup = false)

private fun roleSets(warmup: Boolean): KSerializer<List<NewSet>> {
    val list = ListSerializer(NewSet.serializer())
    return object : KSerializer<List<NewSet>> {
        override val descriptor: SerialDescriptor = list.descriptor

        override fun deserialize(decoder: Decoder): List<NewSet> {
            val sets = list.deserialize(decoder)
            return sets.map { it.copy(warmup = warmup) }
        }

        override fun serialize(
            encoder: Encoder,
            value: List<NewSet>,
        ) = list.serialize(encoder, value)
    }
}

/** Body of `POST /api/sessions` for a strength workout. Bike and swim use [NewBikeSession] and [NewSwimSession]. */
@Serializable
data class NewStrengthSession(
    @SerialName("client_request_id") val clientRequestId: String,
    @SerialName("performed_on") val performedOn: CalendarDate,
    val notes: String?,
    val exercises: List<NewSessionExercise>,
)

@Serializable
data class NewBikeSession(
    @SerialName("client_request_id") val clientRequestId: String,
    @SerialName("performed_on") val performedOn: CalendarDate,
    val notes: String?,
    @SerialName("duration_min") val durationMin: Int,
    @SerialName("distance_km") val distanceKm: Double?,
    val kcal: Int?,
)

@Serializable
data class NewSwimSession(
    @SerialName("client_request_id") val clientRequestId: String,
    @SerialName("performed_on") val performedOn: CalendarDate,
    val notes: String?,
    @SerialName("duration_min") val durationMin: Int,
    @SerialName("distance_m") val distanceM: Int?,
    @SerialName("pool_length_m") val poolLengthM: Int?,
    val kcal: Int?,
)
