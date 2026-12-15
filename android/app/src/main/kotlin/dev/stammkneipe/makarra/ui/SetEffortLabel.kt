package dev.stammkneipe.makarra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetType

/** The translated name of a set type (issue #288). */
@Composable
internal fun setTypeLabel(type: SetType): String =
    stringResource(
        when (type) {
            SetType.Normal -> R.string.training_set_type_normal
            SetType.Drop -> R.string.training_set_type_drop
            SetType.Failure -> R.string.training_set_type_failure
            SetType.RestPause -> R.string.training_set_type_rest_pause
        },
    )

/** A whole rating has no decimal; numbers stay locale-free like [dev.stammkneipe.makarra.ui.training.kg]. */
internal fun rpeText(value: Double): String = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()

/** "Drop · RPE 8.5 · RIR 1" of a logged set, null when it has no set type or rating. */
@Composable
internal fun effortLabel(set: SetEntry): String? {
    val parts =
        buildList {
            if (set.setType != SetType.Normal) add(setTypeLabel(set.setType))
            set.rpe?.let { add(stringResource(R.string.training_rpe_value, rpeText(it))) }
            set.rir?.let { add(stringResource(R.string.training_rir_value, it.toString())) }
        }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
