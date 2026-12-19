package dev.stammkneipe.makarra.ui.planning

import java.text.NumberFormat
import java.util.Locale

private const val SECONDS_PER_MINUTE = 60
private const val SECONDS_PER_HOUR = 3600
internal const val METERS_PER_KILOMETER = 1000
private const val KILOMETER_FACTOR = 1000.0
private const val MAX_KILOMETER_FRACTION_DIGITS = 2
private const val SECOND_MINUTE_LIMIT = 60

/** "30 s" below a minute, "1:30 min" from one on, "1:00:05 h" from an hour (iOS `HoldFormat.duration`). */
internal fun holdDurationText(seconds: Int): String {
    val clamped = seconds.coerceAtLeast(0)
    if (clamped < SECOND_MINUTE_LIMIT) return "$clamped s"
    return cardioDurationText(clamped) + if (clamped >= SECONDS_PER_HOUR) " h" else " min"
}

/** "5:00", "12:30", or "1:05:00" from an hour on (iOS `CardioFormat.duration`). */
internal fun cardioDurationText(seconds: Int): String {
    val clamped = seconds.coerceAtLeast(0)
    val hours = clamped / SECONDS_PER_HOUR
    val minutes = (clamped % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val rest = clamped % SECONDS_PER_MINUTE
    return if (hours > 0) {
        "$hours:${twoDigits(minutes)}:${twoDigits(rest)}"
    } else {
        "$minutes:${twoDigits(rest)}"
    }
}

/** Meters as kilometers in the locale, at most two decimals (iOS `CardioFormat.distance`). */
internal fun kilometersText(
    meters: Int,
    locale: Locale,
): String {
    val format =
        NumberFormat.getNumberInstance(locale).apply {
            maximumFractionDigits = MAX_KILOMETER_FRACTION_DIGITS
            minimumFractionDigits = 0
        }
    return format.format(meters / KILOMETER_FACTOR)
}

private fun twoDigits(value: Int): String = value.toString().padStart(2, '0')
