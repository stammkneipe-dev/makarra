package dev.stammkneipe.makarra.ui.training

import dev.stammkneipe.makarra.model.BodySide
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Muscle

/** Everything the builder screen can change, passed once instead of ten callbacks. */
data class SessionBuilderActions(
    val toggle: (Muscle) -> Unit,
    val side: (BodySide) -> Unit,
    val load: () -> Unit,
    val remove: (String) -> Unit,
    val swap: (String, Exercise) -> Unit,
    val add: (Exercise) -> Unit,
    val start: () -> Unit,
    val back: () -> Unit,
)
