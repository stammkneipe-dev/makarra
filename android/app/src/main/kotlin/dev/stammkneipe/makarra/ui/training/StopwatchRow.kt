package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.Stopwatch
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

private const val TICK_MILLIS = 250L

/** What a stopwatch row shows; only one set of the draft can be [Running]. */
internal sealed interface StopwatchPhase {
    /** Start is enabled only when no other stopwatch runs. */
    data class Ready(
        val canStart: Boolean,
    ) : StopwatchPhase

    data class Running(
        val startedAt: Instant,
    ) : StopwatchPhase

    data object Done : StopwatchPhase
}

internal fun stopwatchPhase(
    set: DraftSet,
    running: Stopwatch?,
): StopwatchPhase =
    when {
        set.done -> StopwatchPhase.Done
        running?.setId == set.id -> StopwatchPhase.Running(running.startedAt)
        else -> StopwatchPhase.Ready(canStart = running == null)
    }

/**
 * A hold or a cardio set (issue #157): the target, then Start; while running it counts up from `startedAt`
 * on the wall clock and Stop completes the set. Nothing ticks in the draft.
 */
@Composable
internal fun StopwatchRow(
    label: String,
    set: DraftSet,
    phase: StopwatchPhase,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth().padding(end = GAP, top = GAP, bottom = GAP),
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            if (set.done) Text(label, style = MaterialTheme.typography.labelLarge)
            // Once done, the stored seconds are the result, shown on the right, not a target.
            if (!set.done) Text(targetText(set), style = MaterialTheme.typography.bodyMedium)
        }
        when (phase) {
            is StopwatchPhase.Ready ->
                FilledTonalButton(
                    onClick = onStart,
                    enabled = phase.canStart,
                    modifier = Modifier.heightIn(min = TOUCH_TARGET),
                ) { Text(stringResource(R.string.training_stopwatch_start)) }
            is StopwatchPhase.Running -> Running(phase.startedAt, label, onStop)
            StopwatchPhase.Done ->
                Text("✓ " + clock(set.targetSeconds ?: 0), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun Running(
    startedAt: Instant,
    label: String,
    onStop: () -> Unit,
) {
    var shown by remember(startedAt) { mutableLongStateOf(shownSeconds(startedAt, Instant.now())) }
    LaunchedEffect(startedAt) {
        while (true) {
            delay(TICK_MILLIS)
            shown = shownSeconds(startedAt, Instant.now())
        }
    }
    val stop = stringResource(R.string.training_stopwatch_stop_label, label)
    Text(clock(shown.toInt()), style = MaterialTheme.typography.headlineMedium)
    Button(
        onClick = onStop,
        modifier = Modifier.heightIn(min = TOUCH_TARGET).semantics { contentDescription = stop },
    ) { Text(stringResource(R.string.training_stopwatch_stop)) }
}

/** A hold: its target `m:ss`. Cardio: duration, then level and distance when set. */
@Composable
private fun targetText(set: DraftSet): String {
    val cardio = set.cardio ?: return stringResource(R.string.training_hold_target, clock(set.holdSeconds ?: 0))
    val parts = mutableListOf(clock(cardio.durationS))
    cardio.level?.let { parts += stringResource(R.string.training_cardio_level, it) }
    cardio.distanceM?.let { parts += stringResource(R.string.training_cardio_distance, it) }
    return parts.joinToString(" · ")
}

/** `min(36000, max(0, elapsed))` in whole seconds (issue #157 step 5). */
internal fun shownSeconds(
    startedAt: Instant,
    now: Instant,
): Long = (Duration.between(startedAt, now).toMillis() / MILLIS_PER_SECOND).coerceIn(0L, MAX_STOPWATCH_SECONDS)

private const val MILLIS_PER_SECOND = 1000L
