package dev.stammkneipe.makarra.wear

import dev.stammkneipe.makarra.model.WatchSetLimits
import kotlin.math.abs
import kotlin.math.sign

/** The field the rotary input turns on the set screen, like the Digital Crown's focus on iOS. */
enum class SetField {
    Reps,
    Weight,
}

/**
 * The open set's reps and weight as the watch edits them before they reach the phone (iOS
 * `WatchWorkoutModel.setReps` / `setWeight`). Always inside [WatchSetLimits]; a null weight is
 * body weight and starts from 0 kg once turned.
 */
data class SetEdit(
    val reps: Int,
    val weightKg: Double?,
) {
    /** [steps] rotary steps on [field]: one rep, or [WatchSetLimits.WEIGHT_STEP_KG], each. */
    fun stepped(
        field: SetField,
        steps: Int,
    ): SetEdit =
        when (field) {
            SetField.Reps -> copy(reps = WatchSetLimits.reps(reps + steps))
            SetField.Weight ->
                copy(weightKg = WatchSetLimits.weightKg((weightKg ?: 0.0) + steps * WatchSetLimits.WEIGHT_STEP_KG))
        }

    companion object {
        /** The phone's values, repaired into the Worker bounds (iOS #11). */
        fun of(
            reps: Int,
            weightKg: Double?,
        ): SetEdit = SetEdit(WatchSetLimits.reps(reps), weightKg?.let(WatchSetLimits::weightKg))
    }
}

/**
 * Turns rotary scroll pixels into whole steps. [pixelsPerStep] sets the sensitivity: reps turn
 * slower than weight, as the crown's `.low` and `.medium` do on iOS. The remainder carries over,
 * so slow turns still add up; a turn in the other direction drops it.
 */
class RotarySteps(
    private val pixelsPerStep: Float,
) {
    private var carried = 0f

    fun steps(pixels: Float): Int {
        if (carried != 0f && sign(carried) != sign(pixels)) carried = 0f
        carried += pixels
        val steps = (abs(carried) / pixelsPerStep).toInt() * sign(carried).toInt()
        carried -= steps * pixelsPerStep
        return steps
    }

    fun reset() {
        carried = 0f
    }

    companion object {
        const val REPS_PIXELS_PER_STEP = 60f
        const val WEIGHT_PIXELS_PER_STEP = 30f
    }
}
