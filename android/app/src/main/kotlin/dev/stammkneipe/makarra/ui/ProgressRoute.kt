package dev.stammkneipe.makarra.ui

/** Routes of the Fortschritt tab: the three native sections and the detail screens below them. */
object ProgressRoute {
    /** The tab root: Übersicht | Verlauf | Körper. */
    const val ROOT = "progress"

    /** Old Verlauf links open the history section directly. */
    const val HISTORY = "progress/history"

    /** Old Tracking links open the body section directly. */
    const val BODY = "progress/body"

    private const val EXERCISE = "progress/exercise"
    const val ID = "id"

    fun exercise(id: String) = "$EXERCISE/$id"

    internal const val EXERCISE_PATTERN = "$EXERCISE/{$ID}"
}
