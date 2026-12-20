package dev.stammkneipe.makarra.model

/**
 * What the live set bar reads from the keyboard. The bounds are the API's (`reps` 1…100,
 * `weight_kg` 0…500 kg), a comma, a dot and the Arabic decimal separator all mean the decimal
 * separator, digits may be any script, and unreadable text is never saved.
 */
object SetEntryInput {
    const val MAX_REPS = 100
    const val MAX_WEIGHT_KG = 500.0

    private const val REPS_CHARS = 3
    private const val WEIGHT_CHARS = 6
    private const val DECIMAL_BASE = 10
    private const val ARABIC_DECIMAL_SEPARATOR = '\u066B'

    /** Digits only, so the field never holds what [reps] cannot read. */
    fun repsText(raw: String): String = raw.filter(Char::isDigit).take(REPS_CHARS)

    /** Whole reps 1…100; null for empty, zero or above the bound. */
    fun reps(text: String): Int? {
        if (text.isEmpty() || !text.all(Char::isDigit)) return null
        val value = text.fold(0) { acc, digit -> acc * DECIMAL_BASE + digit.digitToInt() }
        return value.takeIf { it in 1..MAX_REPS }
    }

    /** Digits and every decimal separator, so a half-typed `62,` is kept as typed. */
    fun weightText(raw: String): String =
        raw.filter { it.isDigit() || it == ',' || it == '.' || it == ARABIC_DECIMAL_SEPARATOR }.take(WEIGHT_CHARS)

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

    /** Any script's digit as ASCII, the Arabic separator as the dot the parser reads. */
    private fun asciiDigit(ch: Char): Char =
        when {
            ch.isDigit() -> '0' + ch.digitToInt()
            ch == ARABIC_DECIMAL_SEPARATOR -> '.'
            else -> ch
        }
}
