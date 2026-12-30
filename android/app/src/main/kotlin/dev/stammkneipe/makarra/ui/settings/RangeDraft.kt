package dev.stammkneipe.makarra.ui.settings

import dev.stammkneipe.makarra.model.WeightRange
import java.text.DecimalFormatSymbols
import java.util.Locale

internal const val MAX_RANGES = 10
private const val MAX_KG = 500.0
private const val MIN_STEP_KG = 0.25
private const val MAX_STEP_KG = 100.0
private const val MAX_STEPS = 400

/** Keep partial decimal input separate from the last saved range until all Worker bounds hold. */
internal data class RangeDraft(
    val from: String,
    val to: String,
    val step: String,
) {
    constructor(range: WeightRange, locale: Locale) : this(
        range.minKg.kgText(locale),
        range.maxKg.kgText(locale),
        range.stepKg.kgText(locale),
    )

    fun parsed(): WeightRange? {
        val min = from.kg()
        val max = to.kg()
        val increment = step.kg()
        if (min == null || max == null || increment == null) return null
        return WeightRange(min, max, increment).takeIf {
            min in 0.0..MAX_KG &&
                max in min..MAX_KG &&
                increment in MIN_STEP_KG..MAX_STEP_KG &&
                (max - min) / increment <= MAX_STEPS
        }
    }
}

internal fun Double.kgText(locale: Locale): String {
    val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
    return toBigDecimal().stripTrailingZeros().toPlainString().replace('.', separator)
}

private fun String.kg(): Double? =
    buildString {
        for (char in this@kg.trim()) {
            when {
                char.isDigit() -> append(char.digitToInt())
                char == ',' || char == '.' || char == '٫' -> append('.')
                else -> return null
            }
        }
    }.toDoubleOrNull()
