package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.text.DecimalFormatSymbols
import java.util.Locale

// Endurance plans from /api/endurance-plans (triathlon T1/T2). Recipes are read-only in the app:
// the trainer or the person plans them, the app only shows steps, totals and resolved targets.

private const val SECONDS_PER_MINUTE = 60
private const val SECONDS_PER_HOUR = 3_600
private const val METERS_PER_KILOMETER = 1_000
private const val PERCENT = 100
private const val FTP_ROUNDING = 50
private const val SINGLE_DIGIT = 10
private const val KILOMETER_DECIMALS = 2

@Serializable
enum class EnduranceDiscipline {
    @SerialName("run")
    Run,

    @SerialName("bike")
    Bike,

    @SerialName("swim")
    Swim,
}

/** One target of a step. Exactly one of [seconds] or [value] is set, depending on [kind]. */
@Serializable
data class EnduranceTarget(
    val kind: String,
    val seconds: Int? = null,
    val value: Int? = null,
)

@Serializable
data class EnduranceStep(
    val role: String,
    @SerialName("duration_s") val durationS: Int? = null,
    @SerialName("distance_m") val distanceM: Int? = null,
    @SerialName("recovery_kind") val recoveryKind: String? = null,
    @SerialName("send_off_s") val sendOffS: Int? = null,
    val target: EnduranceTarget? = null,
)

@Serializable
data class EnduranceBlock(
    @SerialName("repeat") val repeatCount: Int,
    val steps: List<EnduranceStep>,
)

@Serializable
data class EnduranceRecipe(
    val version: Int,
    val discipline: EnduranceDiscipline,
    @SerialName("pool_length_m") val poolLengthM: Int? = null,
    val blocks: List<EnduranceBlock>,
)

/** The planned totals the Worker computed with the T1 rules; never stored. */
@Serializable
data class EnduranceSummary(
    @SerialName("warmup_s") val warmupS: Int,
    @SerialName("work_s") val workS: Int,
    @SerialName("recovery_s") val recoveryS: Int,
    @SerialName("cooldown_s") val cooldownS: Int,
    @SerialName("total_s") val totalS: Int,
    @SerialName("work_m") val workM: Int? = null,
    @SerialName("total_m") val totalM: Int? = null,
)

@Serializable
data class EndurancePlan(
    val id: String,
    @SerialName("planned_on") val plannedOn: CalendarDate,
    val title: String,
    val notes: String? = null,
    val discipline: EnduranceDiscipline,
    @SerialName("recipe_version") val recipeVersion: Int,
    val recipe: EnduranceRecipe,
    val revision: Int,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    /** Computed by the Worker; absent in an older reply. */
    val summary: EnduranceSummary? = null,
)

@Serializable
data class EndurancePlanList(
    @Serializable(with = KnownElementsSerializer::class)
    @SerialName("endurance_plans")
    val endurancePlans: List<EndurancePlan>,
)

/** A resolved target, ready for the UI's localized labels. */
sealed interface EnduranceTargetValue {
    data class Pace(
        val seconds: Int,
        val per100M: Boolean,
    ) : EnduranceTargetValue

    data class FtpPercent(
        val percent: Int,
        val watts: Int?,
    ) : EnduranceTargetValue

    data class HeartRateZone(
        val zone: Int,
    ) : EnduranceTargetValue

    data class Rpe(
        val value: Int,
    ) : EnduranceTargetValue
}

/** The target with FTP watts only when [ftpW] is known; null for no target or an unknown kind. */
fun EnduranceTarget?.resolve(ftpW: Int? = null): EnduranceTargetValue? =
    when (this?.kind) {
        "pace_km" -> seconds?.let { EnduranceTargetValue.Pace(it, per100M = false) }
        "pace_100m" -> seconds?.let { EnduranceTargetValue.Pace(it, per100M = true) }
        "ftp_pct" ->
            value?.let {
                EnduranceTargetValue.FtpPercent(
                    it,
                    ftpW?.let { ftp -> (it * ftp + FTP_ROUNDING) / PERCENT },
                )
            }
        "hr_zone" -> value?.let { EnduranceTargetValue.HeartRateZone(it) }
        "rpe" -> value?.let { EnduranceTargetValue.Rpe(it) }
        else -> null
    }

/** Numeric display that needs no resources; labels with words live in the UI. */
object EnduranceFormat {
    /** "5:00", "43:36", "1:05:00" from an hour on. */
    fun clock(seconds: Int): String {
        val clamped = seconds.coerceAtLeast(0)
        val hours = clamped / SECONDS_PER_HOUR
        val minutes = clamped % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
        val rest = clamped % SECONDS_PER_MINUTE
        return if (hours > 0) "$hours:${two(minutes)}:${two(rest)}" else "$minutes:${two(rest)}"
    }

    /** "4:30" from 270 seconds. */
    fun pace(seconds: Int): String = "${seconds / SECONDS_PER_MINUTE}:${two(seconds % SECONDS_PER_MINUTE)}"

    /** "1,2 km" from 1000 m on, "800 m" below, in the device's decimal separator. */
    fun meters(
        meters: Int,
        locale: Locale = Locale.getDefault(),
    ): String {
        if (meters < METERS_PER_KILOMETER) return "$meters m"
        val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        val format = "%.${KILOMETER_DECIMALS}f"
        val kilometers = meters.toDouble() / METERS_PER_KILOMETER
        val padded = String.format(locale, format, kilometers)
        val text = padded.trimEnd('0').trimEnd(separator)
        return "$text km"
    }

    /** The step's measure: "400 m" or "10:00". */
    fun measure(step: EnduranceStep): String {
        val distance = step.distanceM
        return if (distance == null) clock(step.durationS ?: 0) else meters(distance)
    }

    private fun two(value: Int): String = if (value < SINGLE_DIGIT) "0$value" else "$value"
}
