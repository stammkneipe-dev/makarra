package dev.stammkneipe.makarra.model

/**
 * The RPE range shared by the live workout and the history editor (issue #288): 1 to 10 in half
 * steps. An unset rating starts at [RPE_MIN] on the first increase, and one step below it clears
 * the rating again, so the stepper is never stuck at the bottom.
 */
object SetEffort {
    const val RPE_STEP = 0.5
    const val RPE_MIN = 1.0
    const val RPE_MAX = 10.0

    /** One tap on the RPE stepper: null stays unset downwards, starts at 1 upwards, clamps at 10. */
    fun steppedRpe(
        current: Double?,
        step: Int,
    ): Double? {
        if (current == null) return if (step > 0) RPE_MIN else null
        val next = current + step * RPE_STEP
        return when {
            next < RPE_MIN -> null
            next > RPE_MAX -> RPE_MAX
            else -> next
        }
    }
}
