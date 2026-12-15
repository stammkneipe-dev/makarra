package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
sealed interface AfterSet {
    /** Rest [seconds]. Zero means no rest. */
    @Serializable
    @SerialName("rest")
    data class Rest(
        val seconds: Int,
    ) : AfterSet

    /** Next set in the same superset round. No countdown. */
    @Serializable
    @SerialName("next")
    data object Next : AfterSet
}

@Serializable
data class SetTarget(
    val exerciseId: LocalId,
    val setId: LocalId,
)

@Serializable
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

@Serializable
data class WatchStep(
    val set: WatchNextSet,
    val after: AfterSet,
)

@Serializable
data class WatchStopwatch(
    val exerciseId: LocalId,
    val setId: LocalId,
    @Serializable(with = InstantSerializer::class) val startedAt: Instant,
    val targetSeconds: Int?,
)

@Serializable
data class HeartSample(
    @Serializable(with = InstantSerializer::class) val at: Instant,
    val bpm: Int,
)

/**
 * Watch to phone (issue #169): the answer to a snapshot that asks the watch to record. [started] is
 * the `ExerciseRecorder.start` result; the phone selects `recorder = Watch` only for a matching
 * [clientRequestId] with `started`, and falls back to `Phone` at once for `started = false`.
 */
@Serializable
data class WatchAck(
    val clientRequestId: String,
    val started: Boolean,
    @Serializable(with = InstantSerializer::class) val at: Instant,
)

/**
 * Watch to phone at the end of a saved workout (issue #169 step 5): every heart sample of the
 * session, at most one per [WatchRecorderRules.HEART_PUBLISH_INTERVAL_SECONDS] seconds. Sent as a
 * Data Layer asset on `/makarra/heart-series`, never inside the snapshot.
 */
@Serializable
data class HeartSeries(
    val clientRequestId: String,
    val samples: List<HeartSample>,
)

/**
 * Phone to watch (issue #170): the current Berlin week's strength count against its target, as the
 * server's stats refresh computed it. Published on `/makarra/week` when stats refresh; the watch
 * tile only reads it — it never asks the API itself.
 *
 * [weekStart] is the Monday that count belongs to. Null on a payload written before the Monday
 * was stored: the tile keeps the stored count until the next refresh.
 */
@Serializable
data class WatchWeek(
    val strengthSessions: Int,
    val target: Int,
    val weekStart: CalendarDate? = null,
)

/**
 * Phone to watch. The phone is authoritative.
 * [steps] holds at most 60 open sets. [applied] is the command ids the phone has applied.
 * [heartRateBpm] is the latest sample, or null when the watch is not recording.
 */
@Serializable
data class WatchSnapshot(
    val title: String,
    val next: WatchNextSet?,
    @Serializable(with = InstantSerializer::class) val restEndsAt: Instant?,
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

@Serializable
sealed interface WatchEnding {
    val at: Instant

    @Serializable
    @SerialName("saved")
    data class Saved(
        @Serializable(with = InstantSerializer::class) override val at: Instant,
    ) : WatchEnding

    @Serializable
    @SerialName("discarded")
    data class Discarded(
        @Serializable(with = InstantSerializer::class) override val at: Instant,
    ) : WatchEnding
}

@Serializable
sealed interface WatchContext {
    @Serializable
    @SerialName("idle")
    data object Idle : WatchContext

    @Serializable
    @SerialName("workout")
    data class Workout(
        val snapshot: WatchSnapshot,
    ) : WatchContext

    @Serializable
    @SerialName("ended")
    data class Ended(
        val ending: WatchEnding,
    ) : WatchContext
}

/**
 * Watch to phone. [id] is applied once. [sentAt] is the tap time, used when the phone replays it.
 * [appVersion] is the sending wear app's version, so the phone can name it in its diagnostics;
 * null from an older wear app.
 */
@Serializable
data class WatchCommand(
    val id: String,
    @Serializable(with = InstantSerializer::class) val sentAt: Instant,
    val action: Action,
    val appVersion: String? = null,
) {
    @Serializable
    sealed interface Action {
        @Serializable
        @SerialName("complete")
        data class Complete(
            val target: SetTarget,
            val reps: Int,
            val weightKg: Double?,
        ) : Action

        @Serializable
        @SerialName("edit")
        data class Edit(
            val target: SetTarget,
            val reps: Int,
            val weightKg: Double?,
        ) : Action

        @Serializable
        @SerialName("skipRest")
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
