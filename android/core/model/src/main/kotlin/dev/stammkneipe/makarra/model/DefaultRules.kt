package dev.stammkneipe.makarra.model

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sign

/** Port of `src/domain/dates.ts`. */
object DefaultCalendarRules : CalendarRules {
    private val berlin: ZoneId = ZoneId.of("Europe/Berlin")
    private val isoDate = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")

    override fun parseCalendarDate(iso: String): CalendarDate = CalendarDate(local(iso).toString())

    override fun berlinToday(now: Instant): CalendarDate = CalendarDate(LocalDate.ofInstant(now, berlin).toString())

    override fun isoWeekStart(date: CalendarDate): CalendarDate {
        val day = local(date.iso)
        return CalendarDate(day.minusDays(day.dayOfWeek.value - 1L).toString())
    }

    override fun isoWeekEnd(date: CalendarDate): CalendarDate {
        val day = local(date.iso)
        return CalendarDate(day.plusDays(DAYS_PER_WEEK - day.dayOfWeek.value).toString())
    }

    override fun isoWeekday(date: CalendarDate): Int = local(date.iso).dayOfWeek.value

    override fun addDays(
        date: CalendarDate,
        days: Int,
    ): CalendarDate = CalendarDate(local(date.iso).plusDays(days.toLong()).toString())

    /** Only a real `YYYY-MM-DD` date passes. `2026-13-01` and `2026-02-31` throw. */
    private fun local(iso: String): LocalDate {
        val parts = isoDate.matchEntire(iso) ?: throw IllegalArgumentException("not a YYYY-MM-DD date: $iso")
        val (year, month, day) = parts.destructured
        return try {
            LocalDate.of(year.toInt(), month.toInt(), day.toInt())
        } catch (invalid: DateTimeException) {
            throw IllegalArgumentException("not a calendar date: $iso", invalid)
        }
    }

    private const val DAYS_PER_WEEK = 7L
}

/** Port of `setKindOf` and `loggedSet` in `src/domain/set-kind.ts`. */
object DefaultSetRules : SetRules {
    /** The hold an old app's plank of 1 rep stands for (ADR-016). */
    private const val DEFAULT_HOLD_S = 30

    private const val CARDIO_WARMUP = "A cardio set cannot be a warm-up; the cardio exercise is the warm-up."
    private const val STRENGTH_REQUIRED = "Required on a strength exercise."

    override fun setKindOf(
        kind: ExerciseKind,
        measure: ExerciseMeasure,
    ): SetKind? =
        when (kind) {
            ExerciseKind.Bike -> null
            ExerciseKind.Cardio -> SetKind.Cardio
            ExerciseKind.Strength ->
                when (measure) {
                    ExerciseMeasure.Time -> SetKind.Time
                    ExerciseMeasure.Reps -> SetKind.Strength
                }
        }

    override fun checkLoggedSet(
        kind: SetKind,
        input: SetInput,
        warmup: Boolean,
    ): Checked<LoggedSet> {
        val held = if (kind == SetKind.Time) heldInput(input) else input
        kindIssue(kind, held)?.let { return Checked.Fail(it) }

        return when (kind) {
            SetKind.Cardio ->
                if (warmup) {
                    refuse("warmup", CARDIO_WARMUP)
                } else {
                    Checked.Ok(LoggedSet(1, 0.0, held.durationS, held.distanceM, held.level, warmup))
                }
            // A plank without a plate weighs 0 kg; the weight is optional on a time set.
            SetKind.Time -> Checked.Ok(LoggedSet(1, held.weightKg ?: 0.0, held.durationS, null, null, warmup))
            SetKind.Strength -> strength(held, warmup)
        }
    }

    private fun strength(
        input: SetInput,
        warmup: Boolean,
    ): Checked<LoggedSet> {
        val reps = input.reps
        val weightKg = input.weightKg
        return when {
            reps == null -> refuse("reps", STRENGTH_REQUIRED)
            weightKg == null -> refuse("weight_kg", STRENGTH_REQUIRED)
            else -> Checked.Ok(LoggedSet(reps, weightKg, null, null, null, warmup))
        }
    }

    /** Without `duration_s`, reps above 1 on a time set are the seconds held; otherwise [DEFAULT_HOLD_S]. */
    private fun heldInput(input: SetInput): SetInput {
        if (input.durationS != null) return input
        val reps = input.reps ?: 1
        return input.copy(reps = 1, durationS = if (reps > 1) reps else DEFAULT_HOLD_S)
    }

    private fun kindIssue(
        kind: SetKind,
        input: SetInput,
    ): SetIssue? {
        val name =
            when (kind) {
                SetKind.Strength -> return firstPresent(input, intervalFields, "Not allowed on a strength exercise.")
                SetKind.Time -> "time"
                SetKind.Cardio -> "cardio"
            }
        return when {
            input.durationS == null -> SetIssue("duration_s", "Required on a $name exercise.")
            input.reps != null && input.reps != 1 -> SetIssue("reps", "A $name set has reps 1.")
            kind == SetKind.Time -> firstPresent(input, cardioFields, "Not allowed on a time exercise.")
            input.weightKg != null && input.weightKg != 0.0 -> SetIssue("weight_kg", "A cardio set has weight_kg 0.")
            else -> null
        }
    }

    private val intervalFields: List<Pair<String, (SetInput) -> Int?>> =
        listOf("duration_s" to { it.durationS }, "distance_m" to { it.distanceM }, "level" to { it.level })

    private val cardioFields = intervalFields.drop(1)

    private fun firstPresent(
        input: SetInput,
        fields: List<Pair<String, (SetInput) -> Int?>>,
        message: String,
    ): SetIssue? = fields.firstOrNull { (_, read) -> read(input) != null }?.let { (path, _) -> SetIssue(path, message) }

    private fun refuse(
        path: String,
        message: String,
    ): Checked<LoggedSet> = Checked.Fail(SetIssue(path, message))
}

/** Port of `src/domain/supersets.ts`. */
object DefaultSupersetRules : SupersetRules {
    /** Letters A–D fit the Live Activity (ADR-012). */
    override val maxMembers: Int = MAX_MEMBERS

    private const val MAX_MEMBERS = 4

    override fun runs(entries: List<SupersetEntry>): List<List<Int>> {
        val runs = mutableListOf<List<Int>>()
        var current = mutableListOf<Int>()
        entries.forEachIndexed { index, entry ->
            val previous = entries.getOrNull(index - 1)
            val continues = entry.superset != null && previous != null && previous.superset == entry.superset
            if (!continues) {
                if (current.size > 1) runs.add(current)
                current = mutableListOf()
            }
            if (entry.superset != null) current.add(index)
        }
        if (current.size > 1) runs.add(current)
        return runs
    }

    override fun issue(entries: List<SupersetEntry>): SetIssue? {
        val cardio = entries.indexOfFirst { it.kind == SetKind.Cardio && it.superset != null }
        val tooMany = runs(entries).firstOrNull { it.size > maxMembers }?.get(maxMembers)
        return when {
            cardio != -1 -> SetIssue("exercises.$cardio.superset", "Only strength exercises form a superset.")
            tooMany != null -> SetIssue("exercises.$tooMany.superset", "A superset has at most $maxMembers exercises.")
            else -> null
        }
    }
}

/** Port of `ios/Makarra/Features/Training/WarmupRamp.swift`. */
object DefaultWarmupRules : WarmupRules {
    override val barKg: Double = BAR_KG
    override val stepKg: Double = STEP_KG
    override val restSeconds: Int = REST_SECONDS

    /** A null [fraction] is the empty bar. */
    private data class RampStep(
        val fraction: Double?,
        val reps: Int,
    )

    private val steps: List<RampStep> =
        listOf(
            RampStep(fraction = null, reps = 10),
            RampStep(fraction = 0.5, reps = 5),
            RampStep(fraction = 0.7, reps = 3),
            RampStep(fraction = 0.85, reps = 1),
        )

    override fun ramp(workingKg: Double?): List<WarmupStep> {
        if (workingKg == null || workingKg <= barKg) return emptyList()
        val ramp = mutableListOf<WarmupStep>()
        for ((fraction, reps) in steps) {
            val weight = fraction?.let { rounded(it * workingKg) } ?: barKg
            val previous = ramp.lastOrNull()?.weightKg ?: 0.0
            if (weight >= barKg && weight < workingKg && weight > previous) ramp.add(WarmupStep(reps, weight))
        }
        return ramp
    }

    /** Half away from zero, like Swift's `.toNearestOrAwayFromZero`. `kotlin.math.round` is half-even. */
    private fun rounded(kg: Double): Double {
        val steps = kg / stepKg
        return sign(steps) * floor(abs(steps) + HALF) * stepKg
    }

    private const val HALF = 0.5
    private const val BAR_KG = 20.0
    private const val STEP_KG = 2.5
    private const val REST_SECONDS = 60
}

/** Port of `src/domain/tiers.ts` (ADR-018): every tier includes the ones below it. */
object DefaultTierRules : TierRules {
    override fun covers(
        tier: Tier,
        required: Tier,
    ): Boolean = order.indexOf(tier) >= order.indexOf(required)

    /** Lowest first. Listed here rather than read from [Tier.ordinal], so reordering the enum cannot change access. */
    private val order: List<Tier> = listOf(Tier.None, Tier.Plus, Tier.Premium, Tier.Vip)
}

/** Port of `src/domain/swim.ts`. */
object DefaultSwimRules : SwimRules {
    private const val SECONDS_PER_MINUTE = 60
    private const val PER_METERS = 100

    override fun pace(
        durationMin: Int,
        distanceM: Int?,
    ): String? {
        if (distanceM == null || distanceM <= 0) return null
        // JS Math.round rounds half up; for positive values roundToLong does the same.
        val seconds = (durationMin.toDouble() * SECONDS_PER_MINUTE * PER_METERS / distanceM).roundToLong()
        val rest = seconds % SECONDS_PER_MINUTE
        return "${seconds / SECONDS_PER_MINUTE}:${rest.toString().padStart(2, '0')}"
    }
}
