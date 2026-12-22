package dev.stammkneipe.makarra.ui.training

import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.model.ClockText
import dev.stammkneipe.makarra.model.WeightText
import dev.stammkneipe.makarra.ui.Dash
import java.util.Locale

internal val EDGE = Dash.pad
internal val GAP = Dash.row
internal val TOUCH_TARGET = Dash.touchTarget
internal val HAIRLINE = 1.dp

/** Weight buttons move in these steps (issue #155 step 5), a flat 1 kg like iOS and the watch. */
internal const val WEIGHT_STEP_KG = 1.0

/** What the stopwatch shows and stores at most, like the reducer (PLAN.md section 5). */
internal const val MAX_STOPWATCH_SECONDS = 36_000L

/** One step heavier; bodyweight goes to the first step. */
internal fun heavier(weightKg: Double?): Double = (weightKg ?: 0.0) + WEIGHT_STEP_KG

/** One step lighter; the first step goes back to bodyweight, never below zero. */
internal fun lighter(weightKg: Double?): Double? = weightKg?.minus(WEIGHT_STEP_KG)?.takeIf { it > 0.0 }

/** `82.5` or `80`. */
internal fun kg(
    weightKg: Double,
    locale: Locale = Locale.getDefault(),
): String = WeightText.display(weightKg, locale)

/** Seconds as `m:ss`, hours folded into minutes. */
internal fun clock(seconds: Int): String = ClockText.mmss(seconds.toLong())
