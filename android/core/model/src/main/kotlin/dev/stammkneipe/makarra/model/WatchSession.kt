package dev.stammkneipe.makarra.model

import java.time.Duration
import java.time.Instant

/** What the phone does with one watch ack: confirm the watch as recorder, fall back, or ignore it. */
sealed interface WatchAckDecision {
    /** The watch started recording the open draft: select `recorder = Watch`. */
    data class Confirm(
        val clientRequestId: String,
    ) : WatchAckDecision

    /** The watch refused to record: select `recorder = Phone` now, without waiting. */
    data class FallbackPhone(
        val clientRequestId: String,
    ) : WatchAckDecision

    /** Another workout's ack, or no draft: nothing changes. */
    data object Ignore : WatchAckDecision
}

/**
 * The recorder negotiation of issue #169, pure: the phone asks the watch to record by publishing
 * `recorder = Watch`; the draft itself becomes `Watch` only on a matching ack within
 * [ACK_TIMEOUT_SECONDS]. A false ack or the timeout selects `Phone` and republishes.
 */
object WatchRecorderRules {
    /** Seconds the phone waits for the watch ack before it falls back to `Phone` (ADR-021). */
    const val ACK_TIMEOUT_SECONDS = 8L

    /** Seconds without a snapshot after which the watch ends its local exercise (issue #169 step 2). */
    const val STALE_SNAPSHOT_SECONDS = 60L

    /** The fastest cadence for heart side items and series samples (issue #169 steps 4 and 5). */
    const val HEART_PUBLISH_INTERVAL_SECONDS = 5L

    /** The most heart samples a series keeps: three hours at the publish cadence. */
    const val MAX_HEART_SAMPLES = 2160

    fun ackDecision(
        draft: WorkoutDraft?,
        ack: WatchAck,
    ): WatchAckDecision =
        when {
            draft == null || ack.clientRequestId != draft.clientRequestId -> WatchAckDecision.Ignore
            ack.started -> WatchAckDecision.Confirm(ack.clientRequestId)
            else -> WatchAckDecision.FallbackPhone(ack.clientRequestId)
        }

    /**
     * True when an exercise started at [boundSince] got no fresh snapshot after its start for
     * over [STALE_SNAPSHOT_SECONDS] (issue #169 step 2; [lastSnapshotAt] is that fresh snapshot,
     * not the one that triggered the start). Once confirmed, a quiet stretch — a long rest
     * publishes nothing — never ends the binding.
     */
    fun isStale(
        boundSince: Instant?,
        lastSnapshotAt: Instant?,
        now: Instant,
    ): Boolean {
        if (boundSince == null || lastSnapshotAt != null) return false
        return Duration.between(boundSince, now).seconds > STALE_SNAPSHOT_SECONDS
    }

    /** True when a heart sample may be published: the first, or at least the interval after the last. */
    fun heartDue(
        lastPublishedAt: Instant?,
        sampleAt: Instant,
    ): Boolean =
        lastPublishedAt == null ||
            Duration.between(lastPublishedAt, sampleAt).seconds >= HEART_PUBLISH_INTERVAL_SECONDS

    /**
     * The series as it goes to Health Connect: at most one sample per interval (the first of a
     * burst wins), and at most [MAX_HEART_SAMPLES], keeping the newest.
     */
    fun boundedSeries(samples: List<HeartSample>): List<HeartSample> {
        val kept = mutableListOf<HeartSample>()
        for (sample in samples) {
            val last = kept.lastOrNull()
            if (last == null || Duration.between(last.at, sample.at).seconds >= HEART_PUBLISH_INTERVAL_SECONDS) {
                kept.add(sample)
            }
        }
        return kept.takeLast(MAX_HEART_SAMPLES)
    }

    /** [series] with [sample] appended and bounded again. */
    fun appended(
        series: List<HeartSample>,
        sample: HeartSample,
    ): List<HeartSample> = boundedSeries(series + sample)
}

/** What a new phone context means for the exercise the watch bound locally. */
sealed interface WatchBindingDecision {
    /** Keep the current binding (or stay unbound): nothing starts or ends. */
    data object Keep : WatchBindingDecision

    /** Bind and start recording for this workout. */
    data class Start(
        val clientRequestId: String,
    ) : WatchBindingDecision

    /** End the old exercise first, then bind and start for the new workout. */
    data class Replace(
        val clientRequestId: String,
    ) : WatchBindingDecision

    /** End the exercise of the named workout and discard the local session. */
    data class End(
        val clientRequestId: String,
    ) : WatchBindingDecision
}

/**
 * The watch binding of issue #169 steps 1 and 2, pure. A snapshot binds only while it says
 * `recorder = Watch`; `Phone` (and `Off`), a new `clientRequestId`, idle, and ended all end the
 * local exercise. The phone's draft is never touched from here.
 */
object WatchBindingRules {
    fun decide(
        boundId: String?,
        context: WatchContext,
    ): WatchBindingDecision =
        when (context) {
            is WatchContext.Workout -> {
                val snapshot = context.snapshot
                when {
                    snapshot.recorder != HealthRecorder.Watch ->
                        boundId?.let(WatchBindingDecision::End) ?: WatchBindingDecision.Keep
                    boundId == null -> WatchBindingDecision.Start(snapshot.clientRequestId)
                    boundId == snapshot.clientRequestId -> WatchBindingDecision.Keep
                    else -> WatchBindingDecision.Replace(snapshot.clientRequestId)
                }
            }
            WatchContext.Idle, is WatchContext.Ended ->
                boundId?.let(WatchBindingDecision::End) ?: WatchBindingDecision.Keep
        }
}

/**
 * The snapshot after [commands], tapped on the watch but not yet confirmed by the phone, played
 * forward along the steps (PLAN.md section 8). Port of `WatchSnapshot.playing` on iOS: the tap
 * shows at once; the phone's next snapshot corrects it.
 */
fun WatchSnapshot.playing(commands: List<WatchCommand>): WatchSnapshot {
    if (commands.isEmpty()) return this
    val state = PlayingState(this)
    commands.forEach(state::apply)
    return state.finish()
}

/** The play-forward cursor of [playing]: one step of [steps] per completed set. */
private class PlayingState(
    initial: WatchSnapshot,
) {
    private var out = initial
    private var current = initial.next
    private var index = 0
    private val steps = initial.steps

    fun finish(): WatchSnapshot = out.copy(next = current, steps = steps.drop(index))

    fun apply(command: WatchCommand) {
        when (val action = command.action) {
            is WatchCommand.Action.Complete -> complete(action, command.sentAt)
            is WatchCommand.Action.Edit -> edit(action)
            WatchCommand.Action.SkipRest -> skipRest(command.sentAt)
            // The phone saves and answers; the watch shows the save from the outbox, not the steps.
            is WatchCommand.Action.Finish -> Unit
        }
    }

    private fun complete(
        action: WatchCommand.Action.Complete,
        at: Instant,
    ) {
        val set = current
        if (set == null || set.target != action.target || index >= steps.size) {
            if (out.stopwatch?.setId == action.target.setId) out = out.copy(stopwatch = null)
            return
        }
        if (set.usesStopwatch && out.stopwatch?.setId != action.target.setId) {
            startStopwatch(action, set, at)
            return
        }
        out =
            out.copy(
                stopwatch = null,
                restEndsAt = steps[index].after.countdownEnd(at),
                setsDone = out.setsDone + 1,
                workSetsDone = out.workSetsDone?.let { done -> if (set.warmup) done else done + 1 },
            )
        index += 1
        current = steps.getOrNull(index)?.set
    }

    private fun startStopwatch(
        action: WatchCommand.Action.Complete,
        set: WatchNextSet,
        at: Instant,
    ) {
        out =
            out.copy(
                stopwatch =
                    WatchStopwatch(
                        action.target.exerciseId,
                        action.target.setId,
                        at,
                        set.targetSeconds,
                    ),
                restEndsAt = null,
            )
    }

    private fun edit(action: WatchCommand.Action.Edit) {
        val set = current
        if (set != null && set.target == action.target && !set.usesStopwatch) {
            current = set.copy(reps = action.reps, weightKg = action.weightKg)
        }
    }

    private fun skipRest(at: Instant) {
        val end = out.restEndsAt
        if (end != null && end.isAfter(at) && steps.isNotEmpty()) out = out.copy(restEndsAt = null)
    }
}

private val WatchNextSet.usesStopwatch: Boolean
    get() = cardio || timed

/**
 * "Training beenden" on the watch (iOS `WatchWorkoutModel` after #406), pure. The watch sends a
 * [WatchCommand.Action.Finish]; the phone posts and answers with `finishing`, `finishFailed`, or
 * the saved ending. A finish older than [FINISH_TIMEOUT_SECONDS] stops holding the saving screen,
 * so a lost or stuck save never leaves the watch on a spinner.
 */
object WatchFinishRules {
    const val FINISH_TIMEOUT_SECONDS = 30L

    /** The phone takes a finish from the watch: it writes `workSetsDone` (older phones do not). */
    fun supported(snapshot: WatchSnapshot): Boolean = snapshot.workSetsDone != null

    /**
     * A finish for [snapshot]'s workout is on its way, or the phone said it is saving since
     * [finishingSince]; either for less than [FINISH_TIMEOUT_SECONDS] at [now].
     */
    fun saving(
        snapshot: WatchSnapshot,
        pending: List<WatchCommand>,
        finishingSince: Instant?,
        now: Instant,
    ): Boolean {
        val sent =
            pending.lastOrNull { command ->
                val action = command.action
                action is WatchCommand.Action.Finish && action.workout == snapshot.clientRequestId
            }
        return recent(sent?.sentAt, now) || recent(finishingSince, now)
    }

    /** When the phone first said `finishing`, kept while it says so; null once it stops. */
    fun finishingSince(
        previous: Instant?,
        snapshot: WatchSnapshot,
        now: Instant,
    ): Instant? = if (snapshot.finishing == true) previous ?: now else null

    /** Needs a done work set (as on the phone), a phone that takes it, and no save running. */
    fun canFinish(
        played: WatchSnapshot,
        saving: Boolean,
    ): Boolean = (played.workSetsDone ?: 0) > 0 && !saving

    private fun recent(
        since: Instant?,
        now: Instant,
    ): Boolean = since != null && Duration.between(since, now).seconds < FINISH_TIMEOUT_SECONDS
}

private fun AfterSet.countdownEnd(from: Instant): Instant? =
    when (this) {
        is AfterSet.Rest -> if (seconds > 0) from.plusSeconds(seconds.toLong()) else null
        AfterSet.Next -> null
    }

/**
 * The phone stamps every snapshot with a growing `revision` (iOS #406). The Data Layer may hand
 * the watch an older write late; one for the same workout with a lower revision is ignored.
 */
object WatchRevisionRules {
    fun isStale(
        current: WatchContext?,
        incoming: WatchContext,
    ): Boolean {
        val old = current.workoutSnapshot()
        val new = incoming.workoutSnapshot()
        val oldRevision = old?.revision
        val newRevision = new?.revision
        return oldRevision != null &&
            newRevision != null &&
            old.clientRequestId == new.clientRequestId &&
            newRevision < oldRevision
    }
}

private fun WatchContext?.workoutSnapshot(): WatchSnapshot? =
    when (this) {
        is WatchContext.Workout -> snapshot
        WatchContext.Idle, is WatchContext.Ended, null -> null
    }
