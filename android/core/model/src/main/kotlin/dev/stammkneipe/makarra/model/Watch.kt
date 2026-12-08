package dev.stammkneipe.makarra.model

import java.time.Instant

sealed interface AfterSet {
    /** Rest [seconds]. Zero means no rest. */
    data class Rest(
        val seconds: Int,
    ) : AfterSet

    /** Next set in the same superset round. No countdown. */
    data object Next : AfterSet
}

data class SetTarget(
    val exerciseId: LocalId,
    val setId: LocalId,
)

data class WatchNextSet(
    val target: SetTarget,
    val heading: String,
    val label: String,
    val reps: Int,
    val weightKg: Double?,
    val warmup: Boolean,
    val cardio: Boolean,
    val timed: Boolean,
    val targetSeconds: Int?,
)

data class WatchStep(
    val set: WatchNextSet,
    val after: AfterSet,
)

data class WatchStopwatch(
    val exerciseId: LocalId,
    val setId: LocalId,
    val startedAt: Instant,
    val targetSeconds: Int?,
)

data class HeartSample(
    val at: Instant,
    val bpm: Int,
)

/**
 * Phone to watch. The phone is authoritative.
 * [steps] holds at most 60 open sets. [applied] is the command ids the phone has applied.
 * [heartRateBpm] is the latest sample, or null when the watch is not recording.
 */
data class WatchSnapshot(
    val title: String,
    val next: WatchNextSet?,
    val restEndsAt: Instant?,
    val setsDone: Int,
    val setsTotal: Int,
    val clientRequestId: String,
    val recorder: HealthRecorder,
    val steps: List<WatchStep>,
    val applied: List<String>,
    val stopwatch: WatchStopwatch?,
    val heartRateBpm: Int?,
    val ended: WatchEnding?,
)

sealed interface WatchEnding {
    val at: Instant

    data class Saved(
        override val at: Instant,
    ) : WatchEnding

    data class Discarded(
        override val at: Instant,
    ) : WatchEnding
}

sealed interface WatchContext {
    data object Idle : WatchContext

    data class Workout(
        val snapshot: WatchSnapshot,
    ) : WatchContext

    data class Ended(
        val ending: WatchEnding,
    ) : WatchContext
}

/** Watch to phone. [id] is applied once. [sentAt] is the tap time, used when the phone replays it. */
data class WatchCommand(
    val id: String,
    val sentAt: Instant,
    val action: Action,
) {
    sealed interface Action {
        data class Complete(
            val target: SetTarget,
            val reps: Int,
            val weightKg: Double?,
        ) : Action

        data class Edit(
            val target: SetTarget,
            val reps: Int,
            val weightKg: Double?,
        ) : Action

        data object SkipRest : Action
    }
}

interface WatchFlow {
    fun blocks(exercises: List<DraftExercise>): List<List<Int>>

    fun nextOpenSet(exercises: List<DraftExercise>): SetPath?

    fun after(
        path: SetPath,
        exercises: List<DraftExercise>,
    ): AfterSet

    /** "A1" for a superset work set, null for a plain exercise or a warm-up. */
    fun label(
        path: SetPath,
        exercises: List<DraftExercise>,
    ): String?

    fun snapshot(
        draft: WorkoutDraft,
        applied: List<String>,
        heartRateBpm: Int?,
    ): WatchSnapshot
}

data class SetPath(
    val exercise: Int,
    val set: Int,
)
