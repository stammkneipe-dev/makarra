package dev.stammkneipe.makarra.ui.stats

import android.content.res.Resources
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Progression
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.ui.training.clock
import dev.stammkneipe.makarra.ui.training.kg
import java.util.Locale

private fun Resources.locale(): Locale = configuration.locales[0] ?: Locale.getDefault()

/** The suggestion row of one exercise, one text per server `kind`. The numbers are the server's. */
fun Progression.label(res: Resources): String =
    when (this) {
        is Progression.NoHistory -> res.getString(R.string.stats_no_history, sets, reps)
        is Progression.AddWeight ->
            res.getString(
                R.string.stats_add_weight,
                kg(
                    weightKg,
                    res.locale(),
                ),
                sets,
                reps,
            )
        is Progression.AddReps -> res.getString(R.string.stats_add_reps, kg(weightKg, res.locale()))
        is Progression.Repeat ->
            sets.firstOrNull()?.durationS?.let { res.getString(R.string.stats_repeat_hold, clock(it)) }
                ?: res.getString(R.string.stats_repeat)
    }

/** One logged set as `80 × 5`, or its hold time on a time exercise. */
internal fun SetEntry.label(res: Resources): String {
    val hold =
        durationS ?: return res.getString(R.string.stats_set, kg(weightKg, res.locale()), reps)
    return clock(hold)
}
