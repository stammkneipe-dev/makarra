package dev.stammkneipe.makarra.wear

import dev.stammkneipe.makarra.model.WatchSnapshot
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.training.FinishOutcome
import dev.stammkneipe.makarra.training.Finisher
import kotlinx.coroutines.CancellationException
import java.time.Duration
import java.time.Instant

/** Where a finish the watch asked for stands on the phone. */
internal sealed interface WatchFinishState {
    data object None : WatchFinishState

    /** Handed to the live screen at [since]; [commandId] is confirmed once it ends. */
    data class Finishing(
        val commandId: String,
        val workout: String,
        val since: Instant,
    ) : WatchFinishState

    /** The POST failed; the next snapshot says so until the draft changes or the watch retries. */
    data class Failed(
        val workout: String,
    ) : WatchFinishState
}

/**
 * "Training beenden" from the watch, phone side (iOS `PhoneWatchLink.handleFinish` after #406).
 * The watch sends [dev.stammkneipe.makarra.model.WatchCommand.Action.Finish]; [request] hands it
 * to the live screen's own finish through [onRequested], the same path as the phone's button.
 * While it runs, snapshots say `finishing`; the command id is confirmed only once the finish has
 * a result, so a lost snapshot cannot strand the watch. A failed POST marks the next snapshot
 * `finishFailed`, and the watch may send a new finish. Every snapshot also gets a growing
 * `revision`.
 *
 * Without a live screen ([onRequested] null) snapshots carry no `workSetsDone`, so the watch does
 * not offer the finish at all.
 */
class WatchFinishBridge internal constructor(
    private val ledger: WatchCommandLedger,
    private val clock: () -> Instant,
    private val republish: suspend () -> Unit,
) {
    /**
     * Starts the live screen's finish of the open draft. The app graph sets it to the live
     * screen's `finish`; that runs after the watch apply releases the shared lock.
     */
    @Volatile
    var onRequested: (() -> Unit)? = null

    private val lock = Any()
    private var state: WatchFinishState = WatchFinishState.None
    private var lastRevision = 0L
    private var lastDraft: WorkoutDraft? = null

    /** [snapshot] of [draft] with the finish fields and the next revision. */
    internal fun stamp(
        snapshot: WatchSnapshot,
        draft: WorkoutDraft,
    ): WatchSnapshot {
        val current =
            synchronized(lock) {
                // A changed draft ends a failed finish's notice, as a draft sync does on iOS. The
                // retry snapshot after a failure carries the same draft and keeps it.
                if (lastDraft != null && lastDraft != draft && state is WatchFinishState.Failed) {
                    state = WatchFinishState.None
                }
                lastDraft = draft
                state
            }
        val workout = draft.clientRequestId
        return snapshot.copy(
            workSetsDone =
                if (onRequested == null) {
                    null
                } else {
                    draft.exercises.sumOf { exercise -> exercise.sets.count { it.done && !it.warmup } }
                },
            finishing = true.takeIf { current is WatchFinishState.Finishing && current.workout == workout },
            finishFailed = true.takeIf { current is WatchFinishState.Failed && current.workout == workout },
            revision = nextRevision(),
        )
    }

    /**
     * One watch finish for [workout], called under the link's apply lock with the stored [draft].
     * Another workout's, or one without a draft, is confirmed and dropped. A repeat while one runs,
     * or with no live screen, stays unconfirmed: the watch keeps it and shows its own timeout.
     */
    internal fun request(
        commandId: String,
        workout: String,
        draft: WorkoutDraft?,
    ) {
        val start = onRequested
        when {
            ledger.contains(commandId) || isFinishing() -> Unit
            draft == null || draft.clientRequestId != workout -> ledger.admit(commandId)
            start == null -> Unit
            else -> {
                synchronized(lock) { state = WatchFinishState.Finishing(commandId, workout, clock()) }
                start()
            }
        }
    }

    /**
     * The live screen's finish ended. Nothing ran for the watch (a phone tap): no-op. Posted: the
     * id is confirmed and the screen publishes the ending itself. Otherwise the id is confirmed,
     * the state becomes failed, and a snapshot with `finishFailed` goes out.
     */
    suspend fun finished(posted: Boolean) {
        val running =
            synchronized(lock) {
                when (val current = state) {
                    is WatchFinishState.Finishing -> {
                        state = if (posted) WatchFinishState.None else WatchFinishState.Failed(current.workout)
                        current
                    }
                    WatchFinishState.None, is WatchFinishState.Failed -> null
                }
            } ?: return
        ledger.admit(running.commandId)
        if (!posted) republish()
    }

    private fun isFinishing(): Boolean =
        synchronized(lock) {
            val current = state
            current is WatchFinishState.Finishing &&
                Duration.between(current.since, clock()).seconds < STALE_SECONDS
        }

    /** The wall clock in milliseconds, or one past the last when the clock stands or goes back. */
    private fun nextRevision(): Long =
        synchronized(lock) {
            lastRevision = maxOf(lastRevision + 1, clock().toEpochMilli())
            lastRevision
        }

    internal companion object {
        /**
         * A finish the live screen never reported (its screen was gone) stops blocking the next
         * one after this long; twice the watch's own 30 s save window.
         */
        const val STALE_SECONDS = 60L
    }
}

/**
 * The app graph's [Finisher] for the live screen: tells [bridge] how each finish ended, so a
 * finish the watch asked for shows there as saved or failed. A phone tap passes straight through.
 */
class WatchReportingFinisher(
    private val finisher: Finisher,
    private val bridge: WatchFinishBridge,
) : Finisher by finisher {
    override suspend fun finish(): FinishOutcome {
        val outcome = finisher.finish()
        try {
            bridge.finished(posted = outcome == FinishOutcome.Posted)
        } catch (failure: CancellationException) {
            throw failure
        } catch (ignored: WatchTransportException) {
            // No connected watch; its own 30 s timeout offers the finish again.
        } catch (ignored: IllegalStateException) {
            // Play Services unavailable on this device.
        }
        return outcome
    }
}
