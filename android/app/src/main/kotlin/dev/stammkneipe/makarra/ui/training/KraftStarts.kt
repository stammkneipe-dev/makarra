package dev.stammkneipe.makarra.ui.training

import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ProgramRunStatus

/** The two ways into a workout from the overview: empty, or built from tapped muscles. */
data class KraftStarts(
    val startFree: () -> Unit,
    val openBuilder: () -> Unit,
)

/** Where the Kraft tab puts what, iOS `KraftLayout`. */
object KraftLayout {
    /** A program with its own start takes precedence only when no open plan can start today. */
    fun todayFirst(
        todayOpen: List<Plan>,
        run: ProgramRun?,
    ): Boolean = todayOpen.isNotEmpty() || run?.status != ProgramRunStatus.Active || run.next == null
}
