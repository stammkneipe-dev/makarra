package dev.stammkneipe.makarra.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import dev.stammkneipe.makarra.model.SetTarget
import dev.stammkneipe.makarra.model.WatchCommand
import dev.stammkneipe.makarra.model.WatchNextSet
import dev.stammkneipe.makarra.model.playing
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * The watch workout screen (issue #169): the open set, its stopwatch, the running rest, and the
 * heart rate — nothing else. There is no finish or discard here; both happen on the phone. Taps
 * land in the outbox at once and play forward over the snapshot until the phone confirms them.
 * In ambient mode the heart rate and the ticking stop: the display is not refreshed with live
 * sensor values there.
 */
@Composable
fun WorkoutScreen(
    controller: WearWorkoutController,
    outbox: WatchOutbox,
) {
    val state by controller.uiState.collectAsState()
    var pending by remember { mutableStateOf(outbox.pending()) }
    var now by remember { mutableStateOf(Instant.now()) }
    var localStopwatch by remember { mutableStateOf<Pair<SetTarget, Instant>?>(null) }
    val ambient = LocalAmbientModeManager.current?.currentAmbientMode is AmbientMode.Ambient

    LaunchedEffect(state) { pending = outbox.pending() }
    LaunchedEffect(ambient) {
        if (!ambient) {
            while (true) {
                now = Instant.now()
                delay(TICK_MILLIS)
            }
        }
    }

    fun enqueue(action: WatchCommand.Action) {
        outbox.enqueue(WatchCommand(UUID.randomUUID().toString(), Instant.now(), action))
        pending = outbox.pending()
    }

    MaterialTheme {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            WorkoutBody(
                state,
                RecordingFrame(pending, now, ambient, localStopwatch),
                RecordingActions({ localStopwatch = it }, ::enqueue),
            )
        }
    }
}

@Composable
private fun WorkoutBody(
    state: WearUiState,
    frame: RecordingFrame,
    actions: RecordingActions,
) {
    when (val current = state) {
        WearUiState.Idle, WearUiState.StaleEnded ->
            Text(stringResource(R.string.wear_start_on_phone), textAlign = TextAlign.Center)
        WearUiState.EndedSaved ->
            Text(stringResource(R.string.wear_saved), textAlign = TextAlign.Center)
        WearUiState.EndedDiscarded ->
            Text(stringResource(R.string.wear_discarded), textAlign = TextAlign.Center)
        is WearUiState.EndedAbnormally ->
            Text(
                stringResource(
                    if (current.reason == RecorderAbnormalEnd.PermissionLost) {
                        R.string.wear_ended_permission_lost
                    } else {
                        R.string.wear_ended_taken_over
                    },
                ),
                textAlign = TextAlign.Center,
            )
        is WearUiState.Recording ->
            RecordingContent(state = current, frame = frame, actions = actions)
    }
}

/** One frame of the recording screen: the pending taps and the clock as last ticked. */
private data class RecordingFrame(
    val pending: List<WatchCommand>,
    val now: Instant,
    val ambient: Boolean,
    val localStopwatch: Pair<SetTarget, Instant>?,
)

/** The two taps of the recording screen, bundled to keep its signature readable. */
private class RecordingActions(
    val onLocalStopwatch: (Pair<SetTarget, Instant>?) -> Unit,
    val onEnqueue: (WatchCommand.Action) -> Unit,
)

@Composable
private fun RecordingContent(
    state: WearUiState.Recording,
    frame: RecordingFrame,
    actions: RecordingActions,
) {
    val played = state.snapshot.playing(frame.pending)
    val next = played.next
    Text(state.snapshot.title, textAlign = TextAlign.Center)
    Text(
        stringResource(R.string.wear_sets_done, played.setsDone, state.snapshot.setsTotal),
        textAlign = TextAlign.Center,
    )
    if (!frame.ambient && state.heartRateBpm != null) {
        Text(stringResource(R.string.wear_heart_rate, state.heartRateBpm), textAlign = TextAlign.Center)
    }
    if (next == null) {
        Text(stringResource(R.string.wear_done_finish_on_phone), textAlign = TextAlign.Center)
        return
    }
    Text(next.heading, textAlign = TextAlign.Center)
    Text(setLine(next), textAlign = TextAlign.Center)
    val stopwatchStartedAt =
        played.stopwatch?.startedAt ?: frame.localStopwatch?.takeIf { it.first == next.target }?.second
    if (stopwatchStartedAt != null) {
        val elapsed = Duration.between(stopwatchStartedAt, frame.now).seconds.coerceAtLeast(0)
        Text(clock(elapsed), textAlign = TextAlign.Center)
    }
    played.restEndsAt?.let { endsAt ->
        val left = Duration.between(frame.now, endsAt).seconds.coerceAtLeast(0)
        Text("${stringResource(R.string.wear_rest)} ${clock(left)}", textAlign = TextAlign.Center)
        Button(
            onClick = { actions.onEnqueue(WatchCommand.Action.SkipRest) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.wear_skip_rest)) }
    }
    if (next.usesStopwatch) {
        StopwatchControls(next, stopwatchStartedAt != null, actions.onLocalStopwatch, actions.onEnqueue)
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Button(
                onClick = {
                    actions.onEnqueue(
                        WatchCommand.Action.Edit(next.target, (next.reps - 1).coerceAtLeast(1), next.weightKg),
                    )
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.wear_fewer_reps)) }
            Button(
                onClick = { actions.onEnqueue(WatchCommand.Action.Edit(next.target, next.reps + 1, next.weightKg)) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.wear_more_reps)) }
        }
        Button(
            onClick = { actions.onEnqueue(WatchCommand.Action.Complete(next.target, next.reps, next.weightKg)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.wear_complete)) }
    }
}

@Composable
private fun StopwatchControls(
    next: WatchNextSet,
    running: Boolean,
    onLocalStopwatch: (Pair<SetTarget, Instant>?) -> Unit,
    onEnqueue: (WatchCommand.Action) -> Unit,
) {
    if (running) {
        Button(
            onClick = {
                onLocalStopwatch(null)
                onEnqueue(WatchCommand.Action.Complete(next.target, next.reps, next.weightKg))
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.wear_stop)) }
    } else {
        Button(
            onClick = { onLocalStopwatch(next.target to Instant.now()) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.wear_start)) }
    }
}

private val WatchNextSet.usesStopwatch: Boolean
    get() = cardio || timed

/** "Satz 2 · 8 × 50 kg"; a timed or cardio set shows its target seconds instead. */
private fun setLine(next: WatchNextSet): String {
    val target = next.targetSeconds?.let { "$it s" }
    val work = target ?: "${next.reps} × ${next.weightKg?.let(::trimWeight) ?: "KG"}"
    return "${next.label} · $work"
}

private fun trimWeight(weightKg: Double): String =
    if (weightKg == weightKg.toLong().toDouble()) weightKg.toLong().toString() else weightKg.toString()

/** Seconds as `m:ss`, the stopwatch and rest clock of the watch. */
private fun clock(seconds: Long): String {
    val clamped = seconds.coerceAtLeast(0)
    val rest = clamped % SECONDS_PER_MINUTE
    return "${clamped / SECONDS_PER_MINUTE}:${rest.toString().padStart(2, '0')}"
}

private const val TICK_MILLIS = 1000L
private const val SECONDS_PER_MINUTE = 60L
