package dev.stammkneipe.makarra.ui.exercises

import dev.stammkneipe.makarra.model.Exercise
import java.text.Normalizer
import java.util.Locale

/**
 * #154 step 2, widened for the 0.3.9 feedback: on the device, over the name the app shows and the
 * catalog's English and German names, so "plank" finds "Unterarmstütz" without switching language.
 * Every word of the query must appear in one of the names, in any order and inside compounds;
 * case, umlauts, accents and punctuation do not matter. A blank query keeps every row.
 */
fun filterExercises(
    exercises: List<Exercise>,
    query: String,
): List<Exercise> {
    val words = searchWords(query)
    if (words.isEmpty()) return exercises
    return exercises.filter { it.matchesSearch(words) }
}

/** Whether this exercise's display name, English name or German name answers [query]. */
fun Exercise.matchesSearch(query: String): Boolean = matchesSearch(searchWords(query))

/** Whether one of the exercise's names is exactly [query] after folding, so create offers no duplicate. */
fun Exercise.hasName(query: String): Boolean {
    val needle = searchKey(query)
    if (needle.isEmpty()) return false
    return listOfNotNull(displayName, name, nameDe).any { searchKey(it) == needle }
}

private fun Exercise.matchesSearch(words: List<String>): Boolean {
    if (words.isEmpty()) return true
    val haystack = listOfNotNull(displayName, name, nameDe).joinToString(" ") { searchKey(it) }
    // Each word may sit inside a compound ("drücken" in "bankdrücken"), and the whole query
    // without spaces may match a compound ("bank drücken").
    return words.all { haystack.contains(it) } || haystack.replace(" ", "").contains(words.joinToString(""))
}

/**
 * Lowercased, accents stripped (ü to u), ß to ss, ae/oe/ue folded to a/o/u, punctuation turned into
 * spaces. Both spellings of an umlaut therefore meet: "bankdruecken" and "bankdrücken" are equal.
 */
fun searchKey(text: String): String {
    val folded = text.lowercase(Locale.ROOT).replace("ß", "ss")
    // NFD splits "ü" into "u" plus a combining mark; drop the marks, keep the base letter.
    val decomposed = Normalizer.normalize(folded, Normalizer.Form.NFD).replace(combiningMarks, "")
    val plain = StringBuilder(decomposed.length)
    for (char in decomposed) {
        if (char.isLetterOrDigit()) plain.append(char) else plain.append(' ')
    }
    return plain
        .toString()
        .replace("ae", "a")
        .replace("oe", "o")
        .replace("ue", "u")
        .split(' ')
        .filter(String::isNotEmpty)
        .joinToString(" ")
}

private val combiningMarks = Regex("\\p{M}+")

/** [searchKey] split into the words a query asks for. */
fun searchWords(query: String): List<String> = searchKey(query).split(' ').filter(String::isNotEmpty)

/** What a picker offers: every exercise except an archived own one. The caller drops bike if it must. */
fun pickable(exercises: List<Exercise>): List<Exercise> = exercises.filter { it.archivedAt == null }
