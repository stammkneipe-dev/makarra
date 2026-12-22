package dev.stammkneipe.makarra.model

import java.text.DecimalFormatSymbols
import java.util.Locale

/** How a weight in kg is written: one rule for the phone and the watch (#332). */
object WeightText {
    /**
     * The display form: `80`, `82.5`, `1.25`; up to two decimals like iOS, trailing zeros dropped.
     * One decimal rounded real plates away (`1.25` showed as `1.3`).
     */
    fun display(
        weightKg: Double,
        locale: Locale = Locale.getDefault(),
    ): String {
        if (weightKg % 1.0 == 0.0) return weightKg.toLong().toString()
        val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        return String.format(locale, "%.2f", weightKg).trimEnd('0').trimEnd(separator)
    }

    /** The exact stored value for an editable field: `82.25` stays `82.25`, so a save keeps it. */
    fun exact(weightKg: Double): String {
        if (weightKg % 1.0 == 0.0) return weightKg.toLong().toString()
        return weightKg.toString()
    }
}

/** Durations as `m:ss`, hours folded into minutes: one rule for the phone and the watch (#332). */
object ClockText {
    private const val SECONDS_PER_MINUTE = 60

    /** [seconds] as `m:ss`; a negative value counts as zero (the watch's rest clock can go below). */
    fun mmss(seconds: Long): String {
        val clamped = seconds.coerceAtLeast(0)
        val rest = clamped % SECONDS_PER_MINUTE
        return "${clamped / SECONDS_PER_MINUTE}:${rest.toString().padStart(2, '0')}"
    }
}
