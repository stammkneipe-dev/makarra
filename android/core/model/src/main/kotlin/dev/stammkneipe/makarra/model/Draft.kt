package dev.stammkneipe.makarra.model

import java.time.Instant

data class CardioInterval(
    val durationS: Int,
    val level: Int?,
    val distanceM: Int?,
)

data class DraftSet(
    val id: LocalId,
    val reps: Int,
    val weightKg: Double?,
    val restSeconds: Int,
    val done: Boolean,
    val cardio: CardioInterval?,
    val warmup: Boolean,
    val holdSeconds: Int?,
) {
    val usesStopwatch: Boolean
        get() = holdSeconds != null || cardio != null

    val targetSeconds: Int?
        get() = holdSeconds ?: cardio?.durationS
}

data class DraftExercise(
    val id: LocalId,
    val exerciseId: String,
    val name: String,
    val kind: ExerciseKind,
    val measure: ExerciseMeasure,
    val notes: String?,
    val sets: List<DraftSet>,
    val superset: Int?,
)

data class Stopwatch(
    val exerciseId: LocalId,
    val setId: LocalId,
    val startedAt: Instant,
    val targetSeconds: Int?,
    val cued: Boolean,
)

sealed interface RestState {
    data object Idle : RestState

    data class Running(
        val endsAt: Instant,
        val totalSeconds: Int,
    ) : RestState
}

/**
 * The workout in progress. Saved after every change. Posted once, on finish, with the
 * [clientRequestId] created at start.
 */
data class WorkoutDraft(
    val clientRequestId: String,
    val planId: String?,
    val title: String,
    val performedOn: CalendarDate,
    val exercises: List<DraftExercise>,
    val rest: RestState,
    val startedAt: Instant?,
    val recorder: HealthRecorder,
    val stopwatch: Stopwatch?,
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
}
