package dev.stammkneipe.makarra.ui.training

/** The two ways into a workout from the overview: empty, or built from tapped muscles. */
data class KraftStarts(
    val startFree: () -> Unit,
    val openBuilder: () -> Unit,
)
