package dev.stammkneipe.makarra.model

data class LatestBodyweight(
    val measuredOn: CalendarDate,
    val weightKg: Double,
)

data class Profile(
    val displayName: String,
    val heightCm: Int?,
    val weeklyStrengthTarget: Int,
    val latestBodyweight: LatestBodyweight?,
)

data class ProfilePatch(
    val displayName: String?,
    val heightCm: Int?,
    val weeklyStrengthTarget: Int?,
)

data class Bodyweight(
    val id: String,
    val measuredOn: CalendarDate,
    val weightKg: Double,
    val notes: String?,
    val createdAt: String,
)

data class NewBodyweight(
    val measuredOn: CalendarDate,
    val weightKg: Double,
    val notes: String?,
)

data class ApiTokenInfo(
    val id: String,
    val name: String,
    val createdAt: String,
    val lastUsedAt: String?,
    val revokedAt: String?,
    val kind: ApiTokenKind,
    val expiresAt: String?,
)

data class IssuedToken(
    val token: String,
)

data class FieldIssue(
    val path: String,
    val message: String,
)

data class ErrorDetails(
    val id: String?,
    val reason: String?,
    val issues: List<FieldIssue>,
)

data class ErrorBody(
    val code: ErrorCode,
    val message: String,
    val details: ErrorDetails?,
)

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

sealed interface CodeRedemption {
    val label: String

    data class Link(
        val url: String,
        override val label: String,
    ) : CodeRedemption

    data class Program(
        val programId: String,
        val title: String,
        override val label: String,
    ) : CodeRedemption
}

data class WeekStat(
    val weekStart: CalendarDate,
    val weekEnd: CalendarDate,
    val strengthSessions: Int,
    val bikeSessions: Int,
    val swimSessions: Int,
    val swimMinutes: Int,
    val swimDistanceM: Int,
    val metTarget: Boolean,
)

data class WeeksResponse(
    val target: Int,
    val weeks: List<WeekStat>,
)

data class TrendPoint(
    val id: String,
    val measuredOn: CalendarDate,
    val weightKg: Double,
    val notes: String?,
)

data class TrendResponse(
    val from: CalendarDate,
    val to: CalendarDate,
    val points: List<TrendPoint>,
    val latest: TrendPoint?,
    val deltaKg: Double?,
    val windowDeltaKg: Double?,
    val slopeKgPerWeek: Double?,
)

data class SetSnapshot(
    val weightKg: Double,
    val reps: Int,
    val durationS: Int?,
    val performedOn: CalendarDate,
    val sessionId: String,
    val setNumber: Int,
)

data class PersonalBest(
    val exerciseId: String,
    val bestWeight: SetSnapshot?,
    val bestReps: SetSnapshot?,
    val bestEpley: SetSnapshot?,
    val bestEpley1Rm: Double?,
    val bestDuration: SetSnapshot?,
)

data class RepeatSet(
    val setNumber: Int,
    val reps: Int,
    val weightKg: Double,
    val durationS: Int?,
)

sealed interface Progression {
    data class NoHistory(
        val sets: Int,
        val reps: Int,
    ) : Progression

    data class AddWeight(
        val weightKg: Double,
        val reps: Int,
        val sets: Int,
    ) : Progression

    data class AddReps(
        val weightKg: Double,
        val targets: List<RepeatTarget>,
    ) : Progression

    data class Repeat(
        val sets: List<RepeatSet>,
    ) : Progression
}

data class RepeatTarget(
    val setNumber: Int,
    val reps: Int,
)

data class LiftSummary(
    val weightKg: Double,
    val reps: Int,
    val durationS: Int?,
)

data class ExerciseProgress(
    val exerciseId: String,
    val exerciseName: String,
    val exerciseNameDe: String?,
    val exerciseDisplayName: String,
    val muscleGroup: String,
    val lastPerformedOn: CalendarDate,
    val lastBest: LiftSummary,
    val firstBestInWindow: LiftSummary?,
    val sessionsInWindow: Int,
    val suggestion: Progression,
    val lastE1rmKg: Double?,
)

data class ProgressionOverview(
    val exercises: List<ExerciseProgress>,
)

data class E1rmEstimate(
    val e1rmKg: Double,
    val setNumber: Int,
    val reps: Int,
    val weightKg: Double,
)

data class HistoryEntry(
    val sessionId: String,
    val performedOn: CalendarDate,
    val warmupSets: List<SetEntry>,
    val sets: List<SetEntry>,
    val e1rm: E1rmEstimate?,
)

data class ExerciseHistory(
    val exercise: Exercise,
    val entries: List<HistoryEntry>,
)

data class MuscleWeekVolume(
    val muscle: Muscle,
    val sets: Double,
    val directSets: Int,
    val tonnageKg: Int,
)

data class MuscleWeek(
    val weekStart: CalendarDate,
    val weekEnd: CalendarDate,
    val muscles: List<MuscleWeekVolume>,
    val unassignedSets: Int,
)

data class MuscleSummary(
    val muscle: Muscle,
    val currentSets: Double,
    val averageSets: Double?,
    val weeksAveraged: Int,
)

data class MuscleVolume(
    val weeks: List<MuscleWeek>,
    val summary: List<MuscleSummary>,
)
