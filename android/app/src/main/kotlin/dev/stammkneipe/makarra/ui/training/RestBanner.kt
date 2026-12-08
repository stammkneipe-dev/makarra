package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.RestState
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

private const val TICK_MILLIS = 250L

/**
 * The running rest, counted down from `endsAt` on the wall clock, with "Pause überspringen". The draft
 * stores only the end, so this survives process death. TalkBack hears the start and the end (PLAN.md 11).
 */
@Composable
internal fun RestBanner(
    rest: RestState.Running,
    onSkip: () -> Unit,
    now: () -> Instant = Instant::now,
) {
    var left by remember(rest) { mutableLongStateOf(secondsLeft(rest, now())) }
    LaunchedEffect(rest) {
        while (left > 0) {
            delay(TICK_MILLIS)
            left = secondsLeft(rest, now())
        }
    }
    val announce = left == 0L || left == rest.totalSeconds.toLong()
    val text =
        if (left > 0) {
            stringResource(R.string.training_rest_left, clock(left.toInt()))
        } else {
            stringResource(R.string.training_notification_rest_end)
        }
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = EDGE, vertical = GAP),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GAP),
        ) {
            // Only the phase is a live region, so TalkBack does not read every second.
            Text(
                text,
                Modifier.weight(1f).semantics { if (announce) liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium,
            )
            TextButton(onClick = onSkip, modifier = Modifier.heightIn(min = TOUCH_TARGET)) {
                Text(stringResource(R.string.training_rest_skip))
            }
        }
    }
}

/** Whole seconds until the end, rounded up, never negative. */
internal fun secondsLeft(
    rest: RestState.Running,
    now: Instant,
): Long {
    val millis = Duration.between(now, rest.endsAt).toMillis()
    return if (millis <= 0) 0 else (millis + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND
}

private const val MILLIS_PER_SECOND = 1000L
