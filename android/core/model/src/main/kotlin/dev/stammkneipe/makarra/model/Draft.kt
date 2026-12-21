package dev.stammkneipe.makarra.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
data class CardioInterval(
    val durationS: Int,
    val level: Int?,
    val distanceM: Int?,
)

/** One set's reps and weight, kept as the comparison target of [DraftSet.baseline]. */
@Serializable
data class SetBaseline(
    val reps: Int,
    val weightKg: Double?,
)

@Serializable
data class DraftSet(
    val id: LocalId,
    val reps: Int,
    val weightKg: Double?,
    val restSeconds: Int,
    val done: Boolean,
    val cardio: CardioInterval?,
    val warmup: Boolean,
    val holdSeconds: Int?,
    /** Set type and effort rating (issue #288); defaults keep drafts saved before them readable. */
    val setType: SetType = SetType.Normal,
    val rpe: Double? = null,
    val rir: Int? = null,
    /**
     * The reps and weight this set had before its first edit in this workout. A completed set
     * carries its result to untouched sets that still have this target. Null on unedited sets
     * and in drafts saved before it.
     */
    val baseline: SetBaseline? = null,
) {
    val usesStopwatch: Boolean
        get() = holdSeconds != null || cardio != null

    /** A set type other than normal or any rating (issue #288): the option icon highlights. */
    val hasEffort: Boolean
        get() = setType != SetType.Normal || rpe != null || rir != null

    val targetSeconds: Int?
        get() = holdSeconds ?: cardio?.durationS
}

@Serializable
data class DraftExercise(
    val id: LocalId,
    val exerciseId: String,
    val name: String,
    val kind: ExerciseKind,
    val measure: ExerciseMeasure,
    val notes: String?,
    val sets: List<DraftSet>,
    val superset: Int?,
    /** Barbell drives the plate hints (ADR-029); absent in drafts saved before it. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @Serializable(with = UnknownEquipmentAsNull::class)
    val equipment: ExerciseEquipment? = null,
    /**
     * Work sets that left this entry in an earlier swap (issue #276), so its rounds still line up
     * with the superset partners. 0 on plain entries and old drafts.
     */
    val roundOffset: Int = 0,
    /**
     * Set on the entry that took over the open sets of another exercise (issue #276): the catalog id
     * it replaced. Null on plain entries and on drafts saved before the field; the session logs both.
     */
    val replacesExerciseId: String? = null,
)

@Serializable
data class Stopwatch(
    val exerciseId: LocalId,
    val setId: LocalId,
    @Serializable(with = InstantSerializer::class) val startedAt: Instant,
    val targetSeconds: Int?,
    val cued: Boolean,
)

@Serializable
sealed interface RestState {
    @Serializable
    @SerialName("idle")
    data object Idle : RestState

    @Serializable
    @SerialName("running")
    data class Running(
        @Serializable(with = InstantSerializer::class) val endsAt: Instant,
        val totalSeconds: Int,
    ) : RestState
}

/**
 * The workout in progress. Saved after every change. Posted once, on finish, with the
 * [clientRequestId] created at start.
 */
@Serializable
data class WorkoutDraft(
    val clientRequestId: String,
    val planId: String?,
    val title: String,
    val performedOn: CalendarDate,
    val exercises: List<DraftExercise>,
    val rest: RestState,
    @Serializable(with = InstantSerializer::class) val startedAt: Instant?,
    val recorder: HealthRecorder,
    val stopwatch: Stopwatch?,
    /** The server's `started_at` of this draft's plan session; binds a later cancel to this session. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val planStartedAt: String? = null,
)

sealed interface WorkoutCommand {
    data class ToggleSet(
        val exerciseId: LocalId,
        val setId: LocalId,
    ) : WorkoutCommand

    data class EditSet(
        val exerciseId: LocalId,
        val setId: LocalId,
        val reps: Int,
        val weightKg: Double?,
    ) : WorkoutCommand

    data class CompleteSet(
        val exerciseId: LocalId,
        val setId: LocalId,
        val reps: Int,
        val weightKg: Double?,
    ) : WorkoutCommand

    /** Set type, RPE and RIR of an open set (issue #288); the row sends all three it shows. */
    data class EditSetEffort(
        val exerciseId: LocalId,
        val setId: LocalId,
        val setType: SetType,
        val rpe: Double?,
        val rir: Int?,
    ) : WorkoutCommand

    /** Removes one open set; a done set or the exercise's last set is kept. */
    data class RemoveSet(
        val exerciseId: LocalId,
        val setId: LocalId,
    ) : WorkoutCommand

    data class StartStopwatch(
        val exerciseId: LocalId,
        val setId: LocalId,
    ) : WorkoutCommand

    data object CompleteStopwatch : WorkoutCommand

    data object SkipRest : WorkoutCommand

    data object Finish : WorkoutCommand

    data object Discard : WorkoutCommand

    data object MarkPosted : WorkoutCommand
}

sealed interface WorkoutEffect {
    data object None : WorkoutEffect

    data class RestStarted(
        val endsAt: Instant,
        val totalSeconds: Int,
    ) : WorkoutEffect

    data object RestSkipped : WorkoutEffect

    data class StopwatchStarted(
        val setId: LocalId,
        val startedAt: Instant,
        val targetSeconds: Int?,
    ) : WorkoutEffect

    data class ReadyToPost(
        val body: NewStrengthSession,
    ) : WorkoutEffect

    data object FinishRefused : WorkoutEffect

    data object Discarded : WorkoutEffect

    data object DraftCleared : WorkoutEffect
}

data class ReduceResult(
    val draft: WorkoutDraft,
    val effect: WorkoutEffect,
)

/** Pure. Does not touch disk or the network. Specified in docs/android/PLAN.md. */
@Suppress("TooManyFunctions") // One method per live draft edit, like the iOS WorkoutDraft extensions.
interface WorkoutReducer {
    fun reduce(
        draft: WorkoutDraft,
        command: WorkoutCommand,
        at: Instant,
    ): ReduceResult

    fun newWorkout(draft: WorkoutDraft): NewStrengthSession?

    fun fromPlan(
        plan: Plan,
        performedOn: CalendarDate,
        clientRequestId: String,
        at: Instant,
    ): WorkoutDraft

    fun free(
        performedOn: CalendarDate,
        clientRequestId: String,
        title: String,
        at: Instant,
    ): WorkoutDraft

    /**
     * Appends [exercise] with one open set and new ids: 8 reps without weight, a 30 s hold for a time
     * exercise, a 300 s interval for a cardio exercise, each with 120 s rest. A bike exercise is a session
     * of its own, not a set: the draft comes back unchanged.
     */
    fun addExercise(
        draft: WorkoutDraft,
        exercise: Exercise,
    ): WorkoutDraft

    /**
     * Gives this exercise and the next one the same superset number (ADR-012). When [SupersetRules.issue]
     * refuses the group (a cardio member, more than four), the draft comes back unchanged; [linkIssue] says why.
     */
    fun linkWithNext(
        draft: WorkoutDraft,
        exerciseId: LocalId,
    ): WorkoutDraft

    /** Clears the number on the whole adjacent run of the exercise's superset. */
    fun unlink(
        draft: WorkoutDraft,
        exerciseId: LocalId,
    ): WorkoutDraft

    /**
     * Puts the [WarmupRules.ramp] to the first open work weight in front of the work sets, `warmup = true`,
     * rest [WarmupRules.restSeconds] (ADR-009). Open warm-ups are replaced, done ones stay. Holds, cardio,
     * and an empty ramp change nothing.
     */
    fun suggestWarmups(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        ramp: WarmupRules,
    ): WorkoutDraft

    /** Turns a set into a warm-up or back, moved to the end of the warm-ups. A cardio set is a no-op. */
    fun toggleWarmup(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        setId: LocalId,
    ): WorkoutDraft

    /** Appends an open work set copied from the last work set; cardio and the server's cap change nothing. */
    fun addWorkSet(
        draft: WorkoutDraft,
        exerciseId: LocalId,
    ): WorkoutDraft

    /** Adds a warm-up after the last warm-up; cardio and the server's cap change nothing. */
    fun addWarmupSet(
        draft: WorkoutDraft,
        exerciseId: LocalId,
    ): WorkoutDraft

    /** Sets the rest of the open work sets, clamped to 0…900; done sets, warm-ups and cardio keep theirs. */
    fun setRest(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        seconds: Int,
    ): WorkoutDraft

    /** Copies reps and weight of the previous work set into this open one. */
    fun copyPrevious(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        setId: LocalId,
    ): WorkoutDraft

    /** Moves an exercise or its superset block; a running rest and stopwatch keep their ids. */
    fun moveExercise(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        move: ExerciseMove,
    ): WorkoutDraft

    /**
     * Swaps the live exercise for a similar one (issue #276). With no set done the entry is replaced
     * in place; otherwise the done sets stay with the original and the open sets move to a new entry
     * right after it, same superset number. A running stopwatch follows its set. Nothing outside the
     * draft changes.
     */
    fun swapExercise(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        exercise: Exercise,
    ): WorkoutDraft
}
