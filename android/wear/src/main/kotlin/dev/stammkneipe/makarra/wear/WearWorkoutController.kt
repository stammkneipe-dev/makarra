package dev.stammkneipe.makarra.wear

import dev.stammkneipe.makarra.model.HeartSample
import dev.stammkneipe.makarra.model.HeartSeries
import dev.stammkneipe.makarra.model.WatchAck
import dev.stammkneipe.makarra.model.WatchBindingDecision
import dev.stammkneipe.makarra.model.WatchBindingRules
import dev.stammkneipe.makarra.model.WatchContext
import dev.stammkneipe.makarra.model.WatchEnding
import dev.stammkneipe.makarra.model.WatchFinishRules
import dev.stammkneipe.makarra.model.WatchRecorderRules
import dev.stammkneipe.makarra.model.WatchSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

/** One haptic pattern for a rest that ends while the exercise runs (issue #169 step 9). */
fun interface RestVibrator {
    fun vibrate()
}

/** Tells the service to clear the ongoing activity and notify (permission lost, taken over). */
fun interface ExerciseEndedNotifier {
    fun exerciseEnded(reason: RecorderAbnormalEnd)
}

/** What the watch screen shows. The snapshot is the phone's; the watch only plays its taps forward. */
sealed interface WearUiState {
    /** No workout on the phone: start one there. */
    data object Idle : WearUiState

    /**
     * A workout is open; [heartRateBpm] is the live sample while recording, else the snapshot's.
     * [finishingSince] is when the phone first said it is saving this workout, for the watch's
     * 30 s save window ([WatchFinishRules]).
     */
    data class Recording(
        val snapshot: WatchSnapshot,
        val recording: Boolean,
        val heartRateBpm: Int?,
        val finishingSince: Instant? = null,
    ) : WearUiState

    /** The phone saved this workout; the series went out and the exercise ended. */
    data object EndedSaved : WearUiState

    /** The phone discarded this workout; the exercise ended and the series was dropped. */
    data object EndedDiscarded : WearUiState

    /**
     * No fresh snapshot confirmed the binding within a minute of the start (ADR-021): the watch
     * ended its own exercise and cleared the ongoing activity. The phone draft is untouched.
     */
    data object StaleEnded : WearUiState

    /** Health Services ended the exercise itself; the phone draft is untouched. */
    data class EndedAbnormally(
        val reason: RecorderAbnormalEnd,
    ) : WearUiState
}

/**
 * The watch end of the workout (issue #169): binds the Health Services exercise to the phone's
 * snapshot, acks the start, publishes heart rate at most every five seconds as a side item, keeps
 * the bounded series for the finish, vibrates once per rest end, and ends only its own exercise —
 * never the phone's draft. Pure of Android except its ports, so the rules run on the JVM.
 */
class WearWorkoutController(
    val recorder: ExerciseRecorderPort,
    val side: WatchSidePort,
    private val vibrator: RestVibrator,
    private val notifier: ExerciseEndedNotifier,
    private val clock: () -> Instant,
) {
    private val mutableUiState = MutableStateFlow<WearUiState>(WearUiState.Idle)
    val uiState: StateFlow<WearUiState> = mutableUiState

    private var boundId: String? = null
    private var boundSince: Instant? = null
    private var lastSnapshotAt: Instant? = null
    private var lastPublishedHeartAt: Instant? = null
    private var series: List<HeartSample> = emptyList()
    private var vibratedForRestEndsAt: Instant? = null
    private var liveHeartRateBpm: Int? = null
    private var finishingSince: Instant? = null

    /** One phone context arrived: bind, keep, replace, or end by [WatchBindingRules]. */
    suspend fun onContext(context: WatchContext) {
        val now = clock()
        when (val decision = WatchBindingRules.decide(boundId, context)) {
            WatchBindingDecision.Keep -> {
                // A snapshot for the bound workout confirms it afresh; the snapshot that
                // triggered bind does not (bind clears this before it starts the exercise).
                if (context is WatchContext.Workout) lastSnapshotAt = now
                show(context)
            }
            is WatchBindingDecision.Start -> bind(decision.clientRequestId, now, context)
            is WatchBindingDecision.Replace -> {
                endBound()
                bind(decision.clientRequestId, now, context)
            }
            is WatchBindingDecision.End -> endFor(decision.clientRequestId, context)
        }
    }

    /** A heart-rate sample from the recorder: shown at once, published throttled, series kept bounded. */
    suspend fun onHeartRate(bpm: Int?) {
        if (bpm == null) return
        liveHeartRateBpm = bpm
        val bound = boundId ?: return
        val now = clock()
        series = WatchRecorderRules.appended(series, HeartSample(now, bpm))
        if (WatchRecorderRules.heartDue(lastPublishedHeartAt, now)) {
            sendQuietly { side.heart(HeartSample(now, bpm)) }
            lastPublishedHeartAt = now
        }
        val state = mutableUiState.value
        if (state is WearUiState.Recording && state.snapshot.clientRequestId == bound) {
            mutableUiState.value = state.copy(heartRateBpm = bpm)
        }
    }

    /**
     * The once-a-second housekeeping: end an exercise no fresh snapshot confirmed within a minute
     * of its start (ADR-021), and vibrate once when a rest ends while the exercise runs.
     */
    suspend fun tick() {
        val now = clock()
        if (boundId != null && WatchRecorderRules.isStale(boundSince, lastSnapshotAt, now)) {
            endBound()
            mutableUiState.value = WearUiState.StaleEnded
        } else {
            vibrateEndedRest(now)
        }
    }

    private fun vibrateEndedRest(now: Instant) {
        val state = mutableUiState.value
        if (boundId != null && state is WearUiState.Recording) {
            val restEndsAt = state.snapshot.restEndsAt
            if (restEndsAt != null && !now.isBefore(restEndsAt) && vibratedForRestEndsAt != restEndsAt) {
                vibratedForRestEndsAt = restEndsAt
                vibrator.vibrate()
            }
        }
    }

    /**
     * Health Services ended the exercise itself (issue #169 step 8): clear the local binding and
     * let the service clear the ongoing activity and notify. The phone is not told anything; its
     * draft stays exactly as it is.
     */
    fun onAbnormalEnd(reason: RecorderAbnormalEnd) {
        if (boundId == null) return
        boundId = null
        boundSince = null
        lastPublishedHeartAt = null
        series = emptyList()
        mutableUiState.value = WearUiState.EndedAbnormally(reason)
        notifier.exerciseEnded(reason)
    }

    /** The bounded series of the bound workout, for tests and the finish asset. */
    fun series(): List<HeartSample> = series

    private suspend fun bind(
        clientRequestId: String,
        now: Instant,
        context: WatchContext,
    ) {
        // Tentative binding and a cleared confirmation, both before the suspending start: a
        // follow-up snapshot that lands while the start is in flight then confirms this binding
        // instead of starting a second exercise, and a stale end cannot be erased by it either.
        boundId = clientRequestId
        boundSince = now
        lastSnapshotAt = null
        series = emptyList()
        lastPublishedHeartAt = null
        vibratedForRestEndsAt = null
        liveHeartRateBpm = null
        val started =
            try {
                recorder.start()
            } catch (failure: CancellationException) {
                throw failure
            } catch (ignored: Exception) {
                false
            }
        sendQuietly { side.ack(WatchAck(clientRequestId, started, now)) }
        val stillBound = boundId == clientRequestId
        if (!started && stillBound) {
            // The phone falls back to Phone at once; the next snapshot shows Phone and stays unbound.
            boundId = null
            boundSince = null
        }
        // An ending that landed during the start already cleared the binding and the screen.
        if (stillBound) show(context)
    }

    private suspend fun endBound() {
        if (boundId == null) return
        boundId = null
        boundSince = null
        lastPublishedHeartAt = null
        recorder.end()
    }

    private suspend fun endFor(
        clientRequestId: String,
        context: WatchContext,
    ) {
        val ended = if (context is WatchContext.Ended) context.ending else null
        val saved = ended is WatchEnding.Saved
        val finishedSeries = series
        endBound()
        series = emptyList()
        mutableUiState.value =
            when {
                saved -> WearUiState.EndedSaved
                ended != null -> WearUiState.EndedDiscarded
                else -> WearUiState.Idle
            }
        if (saved) {
            sendQuietly {
                side.heartSeries(HeartSeries(clientRequestId, WatchRecorderRules.boundedSeries(finishedSeries)))
            }
        }
        when (context) {
            is WatchContext.Workout -> show(context)
            WatchContext.Idle -> mutableUiState.value = WearUiState.Idle
            is WatchContext.Ended -> Unit
        }
    }

    /** Shows the newest snapshot. Idle and ended contexts leave an ended state on screen. */
    private fun show(context: WatchContext) {
        if (context !is WatchContext.Workout) return
        val snapshot = context.snapshot
        val previous = mutableUiState.value
        val sameWorkout =
            previous is WearUiState.Recording && previous.snapshot.clientRequestId == snapshot.clientRequestId
        finishingSince = WatchFinishRules.finishingSince(finishingSince.takeIf { sameWorkout }, snapshot, clock())
        mutableUiState.value =
            WearUiState.Recording(
                snapshot = snapshot,
                recording = boundId == snapshot.clientRequestId,
                heartRateBpm = liveHeartRateBpm ?: snapshot.heartRateBpm,
                finishingSince = finishingSince,
            )
    }
}

/** A Data Layer failure loses this side item only: the phone's timeout and next sample carry on. */
private suspend fun sendQuietly(send: suspend () -> Unit) {
    try {
        send()
    } catch (failure: CancellationException) {
        throw failure
    } catch (ignored: Exception) {
        // No peer or Play Services hiccup; the exercise and the draft are unaffected.
    }
}
