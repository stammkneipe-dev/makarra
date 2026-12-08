package dev.stammkneipe.makarra.ui.training

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.ReduceResult
import dev.stammkneipe.makarra.model.WorkoutCommand
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutEffect
import dev.stammkneipe.makarra.model.WorkoutReducer
import dev.stammkneipe.makarra.model.appRequestId
import dev.stammkneipe.makarra.training.EffectHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/** The Kraft tab's one screen state: no draft yet read, no workout, or the workout in progress. */
sealed interface LiveState {
    data object Loading : LiveState

    data object Idle : LiveState

    data class Active(
        val draft: WorkoutDraft,
    ) : LiveState
}

/**
 * The live workout (issue #155, ADR-020). Every action runs the reducer on the current draft, saves the
 * result, publishes it, then hands the effect to [effects]. Actions run one at a time, in order.
 */
@Suppress("TooManyFunctions") // One public method per user action of the live workout (issues #155–#159).
class LiveWorkoutViewModel(
    private val drafts: DraftStore,
    private val reducer: WorkoutReducer,
    private val clock: () -> Instant,
    private val effects: EffectHandler = EffectHandler.None,
) : ViewModel() {
    private val mutableState = MutableStateFlow<LiveState>(LiveState.Loading)
    val state: StateFlow<LiveState> = mutableState

    private val lock = Mutex()

    init {
        viewModelScope.launch {
            lock.withLock {
                val draft = stored()
                mutableState.value = if (draft == null) LiveState.Idle else LiveState.Active(draft)
                // A draft from before process death gets its service and alarm back.
                if (draft != null) effects.handle(WorkoutEffect.None, draft)
            }
        }
    }

    /** Refused while a workout exists; the screen hides the button then. */
    fun startFree(
        title: String,
        today: CalendarDate,
    ) = begin { reducer.free(today, appRequestId(), title, clock()) }

    fun startPlan(
        plan: Plan,
        today: CalendarDate,
    ) = begin { reducer.fromPlan(plan, today, appRequestId(), clock()) }

    fun toggle(
        exerciseId: LocalId,
        setId: LocalId,
    ) = command(WorkoutCommand.ToggleSet(exerciseId, setId))

    /** Fewer than one rep or a negative weight is ignored, so the set keeps its previous values. */
    fun edit(
        exerciseId: LocalId,
        setId: LocalId,
        reps: Int,
        weightKg: Double?,
    ) {
        if (reps < 1 || (weightKg != null && weightKg < 0.0)) return
        command(WorkoutCommand.EditSet(exerciseId, setId, reps, weightKg))
    }

    fun skipRest() = command(WorkoutCommand.SkipRest)

    /** Ignored by the reducer while another stopwatch runs (issue #157). */
    fun startStopwatch(
        exerciseId: LocalId,
        setId: LocalId,
    ) = command(WorkoutCommand.StartStopwatch(exerciseId, setId))

    /** Writes the elapsed seconds and completes the set; no running stopwatch is a no-op. */
    fun completeStopwatch() = command(WorkoutCommand.CompleteStopwatch)

    /** A bike exercise is a session of its own and is not added. */
    fun addExercise(exercise: Exercise) {
        if (exercise.kind == ExerciseKind.Bike) return
        change { draft -> ReduceResult(reducer.addExercise(draft, exercise), WorkoutEffect.None) }
    }

    private fun command(command: WorkoutCommand) = change { draft -> reducer.reduce(draft, command, clock()) }

    private fun begin(make: () -> WorkoutDraft) {
        viewModelScope.launch {
            lock.withLock {
                if (mutableState.value != LiveState.Idle) return@withLock
                val draft = make()
                drafts.save(draft)
                mutableState.value = LiveState.Active(draft)
                effects.handle(WorkoutEffect.None, draft)
            }
        }
    }

    /** Runs [step] on the open draft, saves, publishes, then hands the effect on. No draft: no-op. */
    private fun change(step: (WorkoutDraft) -> ReduceResult) {
        viewModelScope.launch {
            lock.withLock {
                val current = mutableState.value
                if (current !is LiveState.Active) return@withLock
                val result = step(current.draft)
                drafts.save(result.draft)
                mutableState.value = current.copy(draft = result.draft)
                effects.handle(result.effect, result.draft)
            }
        }
    }

    /** A stored draft this version cannot read counts as none; starting a new workout replaces the row. */
    private suspend fun stored(): WorkoutDraft? =
        try {
            drafts.load()
        } catch (ignored: IllegalStateException) {
            null
        }
}
