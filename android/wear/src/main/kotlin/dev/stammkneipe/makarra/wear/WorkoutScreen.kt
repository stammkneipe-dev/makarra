package dev.stammkneipe.makarra.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import dev.stammkneipe.makarra.model.ClockText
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
 * heart rate. The layout follows the Apple Watch app (`ios/MakarraWatch/App/WorkoutViews.swift`):
 * reps and weight side by side on the set, turned with the rotary input like the Digital Crown,
 * and "Training beenden" as a flag at the top while a set, stopwatch, or rest shows, or as a
 * button once every set is done; both ask first. Discard stays on the phone. Taps land in the
 * outbox at once and play forward over the snapshot until the phone confirms them. In ambient
 * mode the heart rate and the ticking stop, and the set shows its values as one line.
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
        var confirmingFinish by remember { mutableStateOf(false) }
        val recording =
            when (val current = state) {
                is WearUiState.Recording -> current
                else -> null
            }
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
                RecordingActions({ localStopwatch = it }, ::enqueue) { confirmingFinish = true },
            )
        }
        // Always asked first, as on the phone and the Apple Watch: a raised wrist must not end it.
        FinishDialog(
            visible = confirmingFinish && recording != null,
            onDismiss = { confirmingFinish = false },
            onConfirm = {
                confirmingFinish = false
                val current = recording ?: return@FinishDialog
                val played = current.snapshot.playing(pending)
                val finish = FinishUi.of(current.snapshot, played, pending, current.finishingSince, Instant.now())
                if (finish.supported && finish.canFinish) {
                    enqueue(WatchCommand.Action.Finish(current.snapshot.clientRequestId))
                }
            },
        )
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

/** The taps of the recording screen, bundled to keep its signature readable. */
private class RecordingActions(
    val onLocalStopwatch: (Pair<SetTarget, Instant>?) -> Unit,
    val onEnqueue: (WatchCommand.Action) -> Unit,
    val onFinish: () -> Unit,
)

@Composable
private fun RecordingContent(
    state: WearUiState.Recording,
    frame: RecordingFrame,
    actions: RecordingActions,
) {
    val played = state.snapshot.playing(frame.pending)
    val next = played.next
    val finish = FinishUi.of(state.snapshot, played, frame.pending, state.finishingSince, frame.now)
    if (finish.failed) FinishFailedBanner()
    if (finish.saving) {
        SavingContent()
        return
    }
    // The Apple Watch toolbar's flag: on the running screens; the done screen has its own button.
    if (finish.supported && next != null) FinishFlag(finish.canFinish, actions.onFinish)
    Text(state.snapshot.title, textAlign = TextAlign.Center)
    Text(
        stringResource(R.string.wear_sets_done, played.setsDone, state.snapshot.setsTotal),
        textAlign = TextAlign.Center,
    )
    if (!frame.ambient && state.heartRateBpm != null) {
        Text(stringResource(R.string.wear_heart_rate, state.heartRateBpm), textAlign = TextAlign.Center)
    }
    if (next == null) {
        DoneContent(played, finish, actions.onFinish)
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
    } else if (played.restEndsAt?.isAfter(frame.now) != true) {
        // As on the Apple Watch, the rest screen does not edit or complete the next set: the
        // rotary input must not change it while the rest runs.
        SetEditor(next, frame.ambient, actions.onEnqueue)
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

/**
 * "Satz 2"; a timed or cardio set adds its target seconds. Reps and weight of a rep set show in
 * the [SetEditor] fields below instead, as on the Apple Watch.
 */
private fun setLine(next: WatchNextSet): String {
    val target = next.targetSeconds?.takeIf { next.usesStopwatch }?.let { "$it s" }
    return if (target == null) next.label else "${next.label} · $target"
}

/** Seconds as `m:ss`, the stopwatch and rest clock of the watch. */
private fun clock(seconds: Long): String = ClockText.mmss(seconds)

private const val TICK_MILLIS = 1000L
