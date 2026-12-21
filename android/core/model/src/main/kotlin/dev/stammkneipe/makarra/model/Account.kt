package dev.stammkneipe.makarra.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonClassDiscriminator

@Serializable
data class LatestBodyweight(
    @SerialName("measured_on") val measuredOn: CalendarDate,
    @SerialName("weight_kg") val weightKg: Double,
)

@Serializable
data class Profile(
    @SerialName("display_name") val displayName: String,
    @SerialName("height_cm") val heightCm: Int?,
    @SerialName("weekly_strength_target") val weeklyStrengthTarget: Int,
    @SerialName("latest_bodyweight") val latestBodyweight: LatestBodyweight?,
    /** Defaults keep a Worker from before ADR-029 (no keys) decoding. */
    @SerialName("bar_weight_kg") val barWeightKg: Double = 20.0,
    @SerialName("enabled_plates_kg") val enabledPlatesKg: List<Double> = Plates.ALL_PLATES,
    @SerialName("plate_colors") val plateColors: Map<String, String> = emptyMap(),
    /** Marked joints (issue #438); defaults keep a Worker before the field decoding. */
    @SerialName("limited_joints") val limitedJoints: List<String> = emptyList(),
) {
    fun plateSettings(): PlateSettings = PlateSettings(barWeightKg, enabledPlatesKg, plateColors)
}

/** `PATCH /api/profile`. A null field is left out of the body, so it stays on the server. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ProfilePatch(
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("display_name") val displayName: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("height_cm") val heightCm: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("weekly_strength_target")
    val weeklyStrengthTarget: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("bar_weight_kg") val barWeightKg: Double? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("enabled_plates_kg")
    val enabledPlatesKg: List<Double>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("plate_colors") val plateColors: Map<String, String>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("limited_joints")
    val limitedJoints: List<String>? = null,
)

@Serializable
data class Bodyweight(
    val id: String,
    @SerialName("measured_on") val measuredOn: CalendarDate,
    @SerialName("weight_kg") val weightKg: Double,
    val notes: String?,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class NewBodyweight(
    @SerialName("measured_on") val measuredOn: CalendarDate,
    @SerialName("weight_kg") val weightKg: Double,
    val notes: String?,
)

/** `kind` and `expires_at` are not required in OpenAPI: a server before Talos only had `legacy` tokens. */
@Serializable
data class ApiTokenInfo(
    val id: String,
    val name: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("last_used_at") val lastUsedAt: String?,
    @SerialName("revoked_at") val revokedAt: String?,
    val kind: ApiTokenKind = ApiTokenKind.Legacy,
    @SerialName("expires_at") val expiresAt: String? = null,
)

@Serializable
data class IssuedToken(
    val token: String,
)

@Serializable
data class FieldIssue(
    val path: String,
    val message: String,
)

@Serializable
data class ErrorDetails(
    val id: String? = null,
    val reason: String? = null,
    val issues: List<FieldIssue> = emptyList(),
    /** client_outdated: where to update, when the deployment configures a link (ADR-027). */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("store_url")
    val storeUrl: String? = null,
)

/** On the wire this sits under `error`: `{"error":{"code","message","details"}}`. See [ErrorBodySerializer]. */
@Serializable(with = ErrorBodySerializer::class)
data class ErrorBody(
    val code: ErrorCode,
    val message: String,
    val details: ErrorDetails?,
)

object ErrorBodySerializer : KSerializer<ErrorBody> {
    @Serializable
    private data class Inner(
        val code: ErrorCode,
        val message: String,
        val details: ErrorDetails? = null,
    )

    @Serializable
    private data class Envelope(
        val error: Inner,
    )

    override val descriptor: SerialDescriptor = Envelope.serializer().descriptor

    override fun deserialize(decoder: Decoder): ErrorBody {
        val inner = Envelope.serializer().deserialize(decoder).error
        return ErrorBody(inner.code, inner.message, inner.details)
    }

    override fun serialize(
        encoder: Encoder,
        value: ErrorBody,
    ) = Envelope.serializer().serialize(encoder, Envelope(Inner(value.code, value.message, value.details)))
}

/**
 * `tier: "none"` alone is [None]. Any other tier is [Paid] and needs `proof`, `expires_at`, and `ory_id`;
 * without them [EntitlementSerializer] throws a [SerializationException] for this object only.
 */
@Serializable(with = EntitlementSerializer::class)
sealed interface Entitlement {
    val tier: Tier

    data object None : Entitlement {
        override val tier: Tier
            get() = Tier.None
    }

    data class Paid(
        override val tier: Tier,
        val proof: String,
        val expiresAt: String,
        val oryId: String,
    ) : Entitlement
}

@OptIn(ExperimentalSerializationApi::class)
object EntitlementSerializer : KSerializer<Entitlement> {
    /** `none` has no other key on the wire, so the paid fields are left out when absent. */
    @Serializable
    private data class Wire(
        val tier: Tier,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val proof: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("expires_at") val expiresAt: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("ory_id") val oryId: String? = null,
    )

    override val descriptor: SerialDescriptor = Wire.serializer().descriptor

    override fun deserialize(decoder: Decoder): Entitlement {
        val wire = Wire.serializer().deserialize(decoder)
        if (wire.tier == Tier.None) return Entitlement.None
        val proof = wire.proof ?: throw SerializationException("tier ${wire.tier} without proof")
        val expiresAt = wire.expiresAt ?: throw SerializationException("tier ${wire.tier} without expires_at")
        val oryId = wire.oryId ?: throw SerializationException("tier ${wire.tier} without ory_id")
        return Entitlement.Paid(wire.tier, proof, expiresAt, oryId)
    }

    override fun serialize(
        encoder: Encoder,
        value: Entitlement,
    ) = Wire.serializer().serialize(
        encoder,
        when (value) {
            Entitlement.None -> Wire(Tier.None)
            is Entitlement.Paid -> Wire(value.tier, value.proof, value.expiresAt, value.oryId)
        },
    )
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("kind")
sealed interface CodeRedemption {
    val label: String

    @Serializable
    @SerialName("link")
    data class Link(
        val url: String,
        override val label: String,
    ) : CodeRedemption

    @Serializable
    @SerialName("program")
    data class Program(
        @SerialName("program_id") val programId: String,
        val title: String,
        override val label: String,
    ) : CodeRedemption
}

/** The swim fields are not required in OpenAPI: a server before ADR-017 sends none, which is zero. */
@Serializable
data class WeekStat(
    @SerialName("week_start") val weekStart: CalendarDate,
    @SerialName("week_end") val weekEnd: CalendarDate,
    @SerialName("strength_sessions") val strengthSessions: Int,
    @SerialName("bike_sessions") val bikeSessions: Int,
    @SerialName("swim_sessions") val swimSessions: Int = 0,
    @SerialName("swim_minutes") val swimMinutes: Int = 0,
    @SerialName("swim_distance_m") val swimDistanceM: Int = 0,
    @SerialName("met_target") val metTarget: Boolean,
)

/** One day with training from GET /api/stats/weeks; the heatmap colours it by [level]. */
@Serializable
data class TrainingDay(
    @SerialName("performed_on") val performedOn: CalendarDate,
    val sessions: Int,
    @SerialName("strength_sessions") val strengthSessions: Int,
    @SerialName("bike_sessions") val bikeSessions: Int,
    @SerialName("swim_sessions") val swimSessions: Int,
    val minutes: Int,
    @SerialName("distance_m") val distanceM: Int,
    /** 0 rest, 1 to 3 that many sessions, 4 four or more. */
    val level: Int,
)

/** A step of the session or streak ladder; a kind from a newer server stays a plain string. */
@Serializable
data class Milestone(
    val id: String,
    val kind: String,
    val threshold: Int,
    val value: Int,
    val achieved: Boolean,
) {
    val isSessions: Boolean get() = kind == "sessions"
    val isStreak: Boolean get() = kind == "streak"
}

/** [days] and [milestones] are additive: a server before them sends none. */
@Serializable
data class WeeksResponse(
    val target: Int,
    val weeks: List<WeekStat>,
    val days: List<TrainingDay> = emptyList(),
    val milestones: List<Milestone> = emptyList(),
)

@Serializable
data class TrendPoint(
    val id: String,
    @SerialName("measured_on") val measuredOn: CalendarDate,
    @SerialName("weight_kg") val weightKg: Double,
    val notes: String?,
)

@Serializable
data class TrendResponse(
    val from: CalendarDate,
    val to: CalendarDate,
    val points: List<TrendPoint>,
    val latest: TrendPoint?,
    @SerialName("delta_kg") val deltaKg: Double?,
    @SerialName("window_delta_kg") val windowDeltaKg: Double?,
    @SerialName("slope_kg_per_week") val slopeKgPerWeek: Double?,
)

@Serializable
data class SetSnapshot(
    @SerialName("weight_kg") val weightKg: Double,
    val reps: Int,
    @SerialName("duration_s") val durationS: Int?,
    @SerialName("performed_on") val performedOn: CalendarDate,
    @SerialName("session_id") val sessionId: String,
    @SerialName("set_number") val setNumber: Int,
)

/** On the wire `epley_1rm` sits inside `best_epley`; [PersonalBestSerializer] lifts it to [bestEpley1Rm]. */
@Serializable(with = PersonalBestSerializer::class)
data class PersonalBest(
    val exerciseId: String,
    val bestWeight: SetSnapshot?,
    val bestReps: SetSnapshot?,
    val bestEpley: SetSnapshot?,
    val bestEpley1Rm: Double?,
    val bestDuration: SetSnapshot?,
)

object PersonalBestSerializer : KSerializer<PersonalBest> {
    @Serializable
    private data class EpleySnapshot(
        @SerialName("weight_kg") val weightKg: Double,
        val reps: Int,
        @SerialName("duration_s") val durationS: Int?,
        @SerialName("performed_on") val performedOn: CalendarDate,
        @SerialName("session_id") val sessionId: String,
        @SerialName("set_number") val setNumber: Int,
        @SerialName("epley_1rm") val epley1Rm: Double,
    )

    @Serializable
    private data class Wire(
        @SerialName("exercise_id") val exerciseId: String,
        @SerialName("best_weight") val bestWeight: SetSnapshot?,
        @SerialName("best_reps") val bestReps: SetSnapshot?,
        @SerialName("best_epley") val bestEpley: EpleySnapshot?,
        @SerialName("best_duration") val bestDuration: SetSnapshot? = null,
    )

    override val descriptor: SerialDescriptor = Wire.serializer().descriptor

    override fun deserialize(decoder: Decoder): PersonalBest {
        val wire = Wire.serializer().deserialize(decoder)
        val epley = wire.bestEpley
        return PersonalBest(
            exerciseId = wire.exerciseId,
            bestWeight = wire.bestWeight,
            bestReps = wire.bestReps,
            bestEpley =
                epley?.let {
                    SetSnapshot(it.weightKg, it.reps, it.durationS, it.performedOn, it.sessionId, it.setNumber)
                },
            bestEpley1Rm = epley?.epley1Rm,
            bestDuration = wire.bestDuration,
        )
    }

    override fun serialize(
        encoder: Encoder,
        value: PersonalBest,
    ) {
        val snapshot = value.bestEpley
        val e1rm = value.bestEpley1Rm
        val epley =
            if (snapshot == null || e1rm == null) {
                null
            } else {
                EpleySnapshot(
                    snapshot.weightKg,
                    snapshot.reps,
                    snapshot.durationS,
                    snapshot.performedOn,
                    snapshot.sessionId,
                    snapshot.setNumber,
                    e1rm,
                )
            }
        Wire.serializer().serialize(
            encoder,
            Wire(value.exerciseId, value.bestWeight, value.bestReps, epley, value.bestDuration),
        )
    }
}

/** `duration_s` is only sent on a time exercise. */
@Serializable
data class RepeatSet(
    @SerialName("set_number") val setNumber: Int,
    val reps: Int,
    @SerialName("weight_kg") val weightKg: Double,
    @SerialName("duration_s") val durationS: Int? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("kind")
sealed interface Progression {
    @Serializable
    @SerialName("no_history")
    data class NoHistory(
        val sets: Int,
        val reps: Int,
    ) : Progression

    @Serializable
    @SerialName("add_weight")
    data class AddWeight(
        @SerialName("weight_kg") val weightKg: Double,
        val reps: Int,
        val sets: Int,
    ) : Progression

    @Serializable
    @SerialName("add_reps")
    data class AddReps(
        @SerialName("weight_kg") val weightKg: Double,
        val targets: List<RepeatTarget>,
    ) : Progression

    @Serializable
    @SerialName("repeat")
    data class Repeat(
        val sets: List<RepeatSet>,
    ) : Progression
}

@Serializable
data class RepeatTarget(
    @SerialName("set_number") val setNumber: Int,
    val reps: Int,
)

@Serializable
data class LiftSummary(
    @SerialName("weight_kg") val weightKg: Double,
    val reps: Int,
    @SerialName("duration_s") val durationS: Int?,
)

@Serializable
data class ExerciseProgress(
    @SerialName("exercise_id") val exerciseId: String,
    @SerialName("exercise_name") val exerciseName: String,
    @SerialName("exercise_name_de") val exerciseNameDe: String?,
    @SerialName("exercise_display_name") val exerciseDisplayName: String,
    @SerialName("muscle_group") val muscleGroup: String,
    @SerialName("last_performed_on") val lastPerformedOn: CalendarDate,
    @SerialName("last_best") val lastBest: LiftSummary,
    @SerialName("first_best_in_window") val firstBestInWindow: LiftSummary?,
    @SerialName("sessions_in_window") val sessionsInWindow: Int,
    val suggestion: Progression,
    @SerialName("last_e1rm_kg") val lastE1rmKg: Double?,
)

/** `GET /api/exercises/{id}/progression`. */
@Serializable
data class ExerciseProgression(
    @SerialName("exercise_id") val exerciseId: String,
    val suggestion: Progression,
)

/** An entry with a suggestion `kind` this build does not know is dropped. */
@Serializable
data class ProgressionOverview(
    @Serializable(with = KnownElementsSerializer::class) val exercises: List<ExerciseProgress>,
)

@Serializable
data class E1rmEstimate(
    @SerialName("e1rm_kg") val e1rmKg: Double,
    @SerialName("set_number") val setNumber: Int,
    val reps: Int,
    @SerialName("weight_kg") val weightKg: Double,
)

@Serializable
data class HistoryEntry(
    @SerialName("session_id") val sessionId: String,
    @SerialName("performed_on") val performedOn: CalendarDate,
    @SerialName("warmup_sets") val warmupSets: List<SetEntry>,
    val sets: List<SetEntry>,
    val e1rm: E1rmEstimate?,
)

@Serializable
data class ExerciseHistory(
    val exercise: Exercise,
    @Serializable(with = KnownElementsSerializer::class) val entries: List<HistoryEntry>,
)

@Serializable
data class MuscleWeekVolume(
    val muscle: Muscle,
    val sets: Double,
    @SerialName("direct_sets") val directSets: Int,
    @SerialName("tonnage_kg") val tonnageKg: Int,
)

/** OpenAPI: "Skip unknown muscle ids." */
@Serializable
data class MuscleWeek(
    @SerialName("week_start") val weekStart: CalendarDate,
    @SerialName("week_end") val weekEnd: CalendarDate,
    @Serializable(with = KnownElementsSerializer::class) val muscles: List<MuscleWeekVolume>,
    @SerialName("unassigned_sets") val unassignedSets: Int,
)

@Serializable
data class MuscleSummary(
    val muscle: Muscle,
    @SerialName("current_sets") val currentSets: Double,
    @SerialName("average_sets") val averageSets: Double?,
    @SerialName("weeks_averaged") val weeksAveraged: Int,
)

@Serializable
data class MuscleVolume(
    val weeks: List<MuscleWeek>,
    @Serializable(with = KnownElementsSerializer::class) val summary: List<MuscleSummary>,
)
