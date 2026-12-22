package dev.stammkneipe.makarra.model

/**
 * What the live set bar reads from the keyboard. The bounds are the API's (`reps` 1…100,
 * `weight_kg` 0…500 kg), a comma, a dot and the Arabic decimal separator all mean the decimal
 * separator, digits may be any script, and unreadable text is never saved.
 */
object SetEntryInput {
    const val MAX_REPS = 100
    const val MAX_WEIGHT_KG = 500.0

    private const val REPS_DIGITS = 3
    private const val WEIGHT_WHOLE_DIGITS = 4
    private const val WEIGHT_FRACTION_DIGITS = 2
    private const val DECIMAL_BASE = 10
    private const val ARABIC_DECIMAL_SEPARATOR = '\u066B'

    /** Digits only, three at most, so the field never holds what [reps] cannot read. */
    fun repsText(raw: String): String = raw.filter(Char::isDigit).take(REPS_DIGITS)

    /** Whole reps 1…100; null for empty, zero or above the bound. */
    fun reps(text: String): Int? {
        if (text.isEmpty() || !text.all(Char::isDigit)) return null
        val value = text.fold(0) { acc, digit -> acc * DECIMAL_BASE + digit.digitToInt() }
        return value.takeIf { it in 1..MAX_REPS }
    }

    /**
     * Digits and at most one decimal separator, shaped like a weight: four whole digits and two
     * decimals. A keystroke past that shape is dropped here, so the field can ignore it and keep
     * its text and cursor.
     */
    fun weightText(raw: String): String {
        val kept = StringBuilder()
        var whole = 0
        var fraction = 0
        var separator = false
        for (ch in raw) {
            val room = if (separator) fraction < WEIGHT_FRACTION_DIGITS else whole < WEIGHT_WHOLE_DIGITS
            when {
                ch.isDigit() && room -> {
                    if (separator) fraction += 1 else whole += 1
                    kept.append(ch)
                }
                isDecimalSeparator(ch) && !separator -> {
                    separator = true
                    kept.append(ch)
                }
            }
        }
        return kept.toString()
    }

    /** `62,5` and `62.5` both read as 62.5; null for empty, unreadable or outside 0…500. */
    fun weightKg(text: String): Double? {
        val ascii =
            text
                .trim()
                .map(::asciiDigit)
                .joinToString("")
                .replace(',', '.')
        return ascii.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..MAX_WEIGHT_KG }
    }

    private fun isDecimalSeparator(ch: Char): Boolean = ch == ',' || ch == '.' || ch == ARABIC_DECIMAL_SEPARATOR

    /** Any script's digit as ASCII, the Arabic separator as the dot the parser reads. */
    private fun asciiDigit(ch: Char): Char =
        when {
            ch.isDigit() -> '0' + ch.digitToInt()
            ch == ARABIC_DECIMAL_SEPARATOR -> '.'
            else -> ch
        }
}
