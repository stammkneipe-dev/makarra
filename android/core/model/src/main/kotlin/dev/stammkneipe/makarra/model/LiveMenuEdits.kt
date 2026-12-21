package dev.stammkneipe.makarra.model

/** The set and order edits of [DefaultWorkoutReducer] (iOS `WorkoutDraft+Sets/Edits/Flow`). Pure. */
internal object LiveMenuEdits {
    private const val STARTER_HOLD_SECONDS = 30
    private const val HOLD_STEP_SECONDS = 5
    private const val HOLD_HALF_DIVISOR = 2
    private const val STARTER_REPS = 8
    private const val STARTER_WARMUP_REPS = 10

    /**
     * Appends an open work set copied from the last work set: reps, weight, rest, and a time set's
     * seconds. A cardio exercise or one at [MAX_WORK_SETS] changes nothing.
     */
    fun addWorkSet(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        newId: () -> LocalId,
    ): WorkoutDraft =
        draft.onExercise(exerciseId) { exercise ->
            if (exercise.isCardioEntry() || exercise.sets.count { !it.warmup } >= MAX_WORK_SETS) {
                exercise
            } else {
                val last = exercise.sets.lastOrNull { !it.warmup }
                val rest = last?.restSeconds ?: DEFAULT_REST_SECONDS
                val next =
                    if (exercise.isTimedEntry()) {
                        DraftSet(
                            id = newId(),
                            reps = 1,
                            weightKg = last?.weightKg,
                            restSeconds = rest,
                            done = false,
                            cardio = null,
                            warmup = false,
                            holdSeconds = last?.holdSeconds ?: STARTER_HOLD_SECONDS,
                        )
                    } else {
                        DraftSet(
                            id = newId(),
                            reps = last?.reps ?: STARTER_REPS,
                            weightKg = last?.weightKg,
                            restSeconds = rest,
                            done = false,
                            cardio = null,
                            warmup = false,
                            holdSeconds = null,
                        )
                    }
                exercise.copy(sets = exercise.sets + next)
            }
        }

    /**
     * Adds an empty-bar warm-up after the last warm-up, or copies the last one. A time exercise warms
     * up with a hold of half the first work set's. Cardio and a full [MAX_WARMUP_SETS] change nothing.
     */
    fun addWarmupSet(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        newId: () -> LocalId,
    ): WorkoutDraft =
        draft.onExercise(exerciseId) { exercise ->
            if (exercise.isCardioEntry() || exercise.sets.count { it.warmup } >= MAX_WARMUP_SETS) {
                exercise
            } else {
                val last = exercise.sets.lastOrNull { it.warmup }
                val next =
                    if (exercise.isTimedEntry()) {
                        val work = exercise.sets.firstOrNull { !it.warmup }?.holdSeconds ?: STARTER_HOLD_SECONDS
                        DraftSet(
                            id = newId(),
                            reps = 1,
                            weightKg = null,
                            restSeconds = DefaultWarmupRules.restSeconds,
                            done = false,
                            cardio = null,
                            warmup = true,
                            holdSeconds = last?.holdSeconds ?: maxOf(HOLD_STEP_SECONDS, work / HOLD_HALF_DIVISOR),
                        )
                    } else {
                        DraftSet(
                            id = newId(),
                            reps = last?.reps ?: STARTER_WARMUP_REPS,
                            weightKg = last?.weightKg ?: DefaultWarmupRules.barKg,
                            restSeconds = DefaultWarmupRules.restSeconds,
                            done = false,
                            cardio = null,
                            warmup = true,
                            holdSeconds = null,
                        )
                    }
                val position = exercise.sets.indexOfLast { it.warmup } + 1
                exercise.copy(sets = exercise.sets.take(position) + next + exercise.sets.drop(position))
            }
        }

    /** Sets the rest of the open work sets of a strength exercise; done sets, warm-ups and cardio keep theirs. */
    fun setRest(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        seconds: Int,
    ): WorkoutDraft {
        val clamped = seconds.coerceIn(REST_MIN_SECONDS, REST_MAX_SECONDS)
        return draft.onExercise(exerciseId) { exercise ->
            if (exercise.isCardioEntry()) {
                exercise
            } else {
                exercise.copy(
                    sets =
                        exercise.sets.map { set ->
                            if (!set.done && !set.warmup) set.copy(restSeconds = clamped) else set
                        },
                )
            }
        }
    }

    /** "Wie Satz davor": reps and weight of the previous work set into this open one. */
    fun copyPrevious(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        setId: LocalId,
    ): WorkoutDraft =
        draft.onExercise(exerciseId) { exercise ->
            val set = exercise.sets.firstOrNull { it.id == setId }
            val previous = previousWorkSet(exercise, setId)
            if (set == null || set.done || previous == null) {
                exercise
            } else {
                exercise.copy(
                    sets =
                        exercise.sets.map {
                            if (it.id == setId) it.copy(reps = previous.reps, weightKg = previous.weightKg) else it
                        },
                )
            }
        }

    /**
     * Removes one open set. The exercise keeps at least one set and done sets stay, so the last set
     * and every completed one are protected. A stopwatch on the removed set is cleared; rest, the
     * set order, supersets and the other exercises are untouched.
     */
    fun removeSet(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        setId: LocalId,
    ): WorkoutDraft {
        val exercise = draft.exercises.firstOrNull { it.id == exerciseId }
        val set = exercise?.sets?.firstOrNull { it.id == setId }
        return when {
            exercise == null || set == null -> draft
            set.done || exercise.sets.size <= 1 -> draft
            else ->
                draft.copy(
                    exercises =
                        draft.exercises.map { entry ->
                            if (entry.id == exerciseId) {
                                entry.copy(sets = entry.sets.filterNot { kept -> kept.id == setId })
                            } else {
                                entry
                            }
                        },
                    stopwatch = draft.stopwatch?.takeUnless { it.setId == setId },
                )
        }
    }

    /** Moves the exercise (or its superset as one block); a running rest and stopwatch go on. */
    fun moveExercise(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        move: ExerciseMove,
    ): WorkoutDraft {
        val index = draft.exercises.indexOfFirst { it.id == exerciseId }
        val reordered = ExerciseOrder.moved(draft.exercises, index, move) ?: return draft
        return draft.copy(exercises = ExerciseOrder.apply(draft.exercises, reordered))
    }

    private fun WorkoutDraft.onExercise(
        exerciseId: LocalId,
        change: (DraftExercise) -> DraftExercise,
    ): WorkoutDraft {
        if (exercises.none { it.id == exerciseId }) return this
        val changed = exercises.map { if (it.id == exerciseId) change(it) else it }
        return if (changed == exercises) this else copy(exercises = changed)
    }
}
