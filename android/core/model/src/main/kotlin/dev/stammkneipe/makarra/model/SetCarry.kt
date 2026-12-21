package dev.stammkneipe.makarra.model

/**
 * Carry-forward of a completed set: what the user really did becomes the suggestion for the
 * exercise's untouched sets that still had the same target. A warm-up, a drop set, a done set,
 * another exercise, the plan or the program are never touched.
 */
internal object SetCarry {
    /**
     * When [achieved] beats [target], the later untouched work sets of the exercise at [path] that
     * still have exactly [target] take the achieved reps and weight. The run stops at a done set or
     * a different target, so deliberate and individually edited targets stay.
     */
    fun carryForward(
        draft: WorkoutDraft,
        path: SetPath,
        target: SetBaseline,
        achieved: SetBaseline,
    ): WorkoutDraft {
        val exercise = draft.exercises.getOrNull(path.exercise)
        val source = exercise?.sets?.getOrNull(path.set)
        return when {
            exercise == null || source == null -> draft
            !carries(source) || !beats(target, achieved) -> draft
            else -> {
                val sets = exercise.sets.toMutableList()
                for (index in path.set + 1 until sets.size) {
                    val next = sets[index]
                    if (!follows(next, target)) break
                    sets[index] = next.copy(reps = achieved.reps, weightKg = achieved.weightKg)
                }
                draft.copy(
                    exercises = draft.exercises.map { if (it.id == exercise.id) exercise.copy(sets = sets) else it },
                )
            }
        }
    }

    /** A reps set that is neither a warm-up nor a drop set: the ones carry-forward may read and write. */
    private fun carries(set: DraftSet): Boolean {
        if (set.warmup || set.setType == SetType.Drop) return false
        return set.cardio == null && set.holdSeconds == null
    }

    /** An untouched, carryable set still at [target]: the next one the performed values may replace. */
    private fun follows(
        set: DraftSet,
        target: SetBaseline,
    ): Boolean {
        if (set.done || !carries(set)) return false
        return set.reps == target.reps && set.weightKg == target.weightKg
    }

    /** True when [achieved] is at least [target] in reps and weight and better in one of them. */
    private fun beats(
        target: SetBaseline,
        achieved: SetBaseline,
    ): Boolean {
        val targetWeight = target.weightKg ?: 0.0
        val achievedWeight = achieved.weightKg ?: 0.0
        return achieved.reps >= target.reps &&
            achievedWeight >= targetWeight &&
            (achieved.reps > target.reps || achievedWeight > targetWeight)
    }
}
