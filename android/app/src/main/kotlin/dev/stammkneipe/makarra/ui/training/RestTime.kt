package dev.stammkneipe.makarra.ui.training

import dev.stammkneipe.makarra.model.RestState
import java.time.Duration
import java.time.Instant

/** Whole seconds until the end, rounded up, never negative. */
internal fun secondsLeft(
    rest: RestState.Running,
    now: Instant,
): Long {
    val millis = Duration.between(now, rest.endsAt).toMillis()
    return if (millis <= 0) 0 else (millis + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND
}

private const val MILLIS_PER_SECOND = 1000L
