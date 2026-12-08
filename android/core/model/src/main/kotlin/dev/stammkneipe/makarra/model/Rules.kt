package dev.stammkneipe.makarra.model

import java.time.Instant

interface CalendarRules {
    fun parseCalendarDate(iso: String): CalendarDate

    fun berlinToday(now: Instant): CalendarDate

    fun isoWeekStart(date: CalendarDate): CalendarDate

    fun isoWeekEnd(date: CalendarDate): CalendarDate

    /** 1 is Monday, 7 is Sunday. */
    fun isoWeekday(date: CalendarDate): Int

    fun addDays(
        date: CalendarDate,
        days: Int,
    ): CalendarDate
}

data class SetInput(
    val reps: Int?,
    val weightKg: Double?,
    val durationS: Int?,
    val distanceM: Int?,
    val level: Int?,
)

data class SetIssue(
    val path: String,
    val message: String,
)

sealed interface Checked<out T> {
    data class Ok<T>(
        val value: T,
    ) : Checked<T>

    data class Fail(
        val issue: SetIssue,
    ) : Checked<Nothing>
}

data class LoggedSet(
    val reps: Int,
    val weightKg: Double,
    val durationS: Int?,
    val distanceM: Int?,
    val level: Int?,
    val warmup: Boolean,
)

interface SetRules {
    /** Null for a bike exercise, which is a session and has no sets. */
    fun setKindOf(
        kind: ExerciseKind,
        measure: ExerciseMeasure,
    ): SetKind?

    /**
     * Port of `src/domain/set-kind.ts`. Keep the English messages.
     * A cardio set cannot be a warm-up.
     */
    fun checkLoggedSet(
        kind: SetKind,
        input: SetInput,
        warmup: Boolean,
    ): Checked<LoggedSet>
}

data class SupersetEntry(
    val superset: Int?,
    val kind: SetKind,
)

interface SupersetRules {
    val maxMembers: Int

    /** Runs of adjacent entries with the same non-null number. A run of one is omitted. */
    fun runs(entries: List<SupersetEntry>): List<List<Int>>

    /** First issue, or null. Messages match `src/domain/supersets.ts`. */
    fun issue(entries: List<SupersetEntry>): SetIssue?
}

data class WarmupStep(
    val reps: Int,
    val weightKg: Double,
)

interface WarmupRules {
    val barKg: Double
    val stepKg: Double
    val restSeconds: Int

    /**
     * Empty bar for 10, then 50, 70 and 85 percent for 5, 3 and 1, rounded to 2.5 kg.
     * Empty when [workingKg] is null or at most the bar. Never reaches the work weight.
     */
    fun ramp(workingKg: Double?): List<WarmupStep>
}

interface TierRules {
    /** True when [tier] includes [required]. `none` never covers a paid tier. */
    fun covers(
        tier: Tier,
        required: Tier,
    ): Boolean
}

interface SwimRules {
    /** Minutes per 100 m as `m:ss`, or null without a positive distance. */
    fun pace(
        durationMin: Int,
        distanceM: Int?,
    ): String?
}
