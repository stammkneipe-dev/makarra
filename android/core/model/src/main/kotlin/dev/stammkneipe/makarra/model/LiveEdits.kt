package dev.stammkneipe.makarra.model

/** The highest superset number a draft uses, like `SupersetLinks.numbers` in `ios/Shared/WorkoutFlow.swift`. */
private const val MAX_SUPERSET_NUMBER = 15
private val SUPERSET_NUMBERS = 1..MAX_SUPERSET_NUMBER

/**
 * Why "Mit nächster Übung verbinden" on [exerciseId] is refused, as [SupersetRules.issue] says it (English,
 * not translated), or null when the link is allowed or there is nothing to link: the last exercise, an
 * unknown id, or a pair that is already one superset.
 */
fun linkIssue(
    draft: WorkoutDraft,
    exerciseId: LocalId,
    rules: SupersetRules = DefaultSupersetRules,
): SetIssue? =
    when (val plan = SupersetLinking.plan(draft.exercises, exerciseId, rules)) {
        is LinkPlan.Refused -> plan.issue
        LinkPlan.Nothing, is LinkPlan.Linked -> null
    }

private sealed interface LinkPlan {
    data object Nothing : LinkPlan

    data class Refused(
        val issue: SetIssue,
    ) : LinkPlan

    data class Linked(
        val numbers: List<Int?>,
    ) : LinkPlan
}

/** Port of `SupersetLinks` in `ios/Shared/WorkoutFlow.swift` (ADR-012), checked with [SupersetRules]. */
private object SupersetLinking {
    fun plan(
        exercises: List<DraftExercise>,
        exerciseId: LocalId,
        rules: SupersetRules,
    ): LinkPlan {
        val numbers = numbers(exercises.map { it.superset }, exercises.indexOfFirst { it.id == exerciseId })
        val group = numbers?.let { (merged, out) -> merged.map { SupersetEntry(out[it], setKind(exercises[it])) } }
        return when {
            numbers == null || group == null -> LinkPlan.Nothing
            else -> rules.issue(group)?.let(LinkPlan::Refused) ?: LinkPlan.Linked(numbers.second)
        }
    }

    /**
     * The members of the joined group and the new numbers, or null when there is nothing to link: no such
     * index, the last one, already one superset, or no number keeps the group apart from its neighbours.
     */
    private fun numbers(
        current: List<Int?>,
        index: Int,
    ): Pair<List<Int>, List<Int?>>? {
        val next = index + 1
        val joined = index != -1 && next < current.size && current[index] != null && current[next] == current[index]
        if (index == -1 || next >= current.size || joined) return null
        val merged = run(current, index) + run(current, next)
        val fresh = SUPERSET_NUMBERS.firstOrNull { it !in current }
        return listOf(current[index], current[next], fresh)
            .asSequence()
            .filterNotNull()
            .map { candidate -> current.mapIndexed { i, old -> if (i in merged) candidate else old } }
            .firstOrNull { run(it, index) == merged }
            ?.let { merged to it }
    }

    /** The adjacent entries with the same number as [index], or just [index] without one. */
    fun run(
        current: List<Int?>,
        index: Int,
    ): List<Int> {
        val number = current[index] ?: return listOf(index)
        var low = index
        while (low > 0 && current[low - 1] == number) low -= 1
        var high = index
        while (high + 1 < current.size && current[high + 1] == number) high += 1
        return (low..high).toList()
    }

    /** A cardio exercise, or one holding a cardio set, is cardio; a bike never reaches a draft. */
    private fun setKind(exercise: DraftExercise): SetKind =
        when {
            exercise.kind == ExerciseKind.Cardio || exercise.sets.any { it.cardio != null } -> SetKind.Cardio
            exercise.measure == ExerciseMeasure.Time -> SetKind.Time
            else -> SetKind.Strength
        }
}

/** The new exercise starts without the old exercise's carried weight; done sets keep theirs. */
private fun DraftSet.withoutCarriedWeight(): DraftSet = if (done) this else copy(weightKg = null)

/** The superset and warm-up edits of [DefaultWorkoutReducer] (issue #158). Pure. */
internal object LiveEdits {
    fun linkWithNext(
        draft: WorkoutDraft,
        exerciseId: LocalId,
    ): WorkoutDraft =
        when (val plan = SupersetLinking.plan(draft.exercises, exerciseId, DefaultSupersetRules)) {
            is LinkPlan.Linked -> draft.withNumbers(plan.numbers)
            LinkPlan.Nothing, is LinkPlan.Refused -> draft
        }

    fun unlink(
        draft: WorkoutDraft,
        exerciseId: LocalId,
    ): WorkoutDraft {
        val index = draft.exercises.indexOfFirst { it.id == exerciseId }
        if (index == -1) return draft
        val current = draft.exercises.map { it.superset }
        val run = SupersetLinking.run(current, index)
        return draft.withNumbers(current.mapIndexed { i, number -> if (i in run) null else number })
    }

    /**
     * Port of `WorkoutDraft.suggestWarmups` on iOS: the open warm-ups of a reps exercise become the ramp to
     * its first open work weight; done warm-ups stay in front. A hold, a cardio exercise, or an empty ramp
     * (no weight, or at most the bar) changes nothing.
     */
    fun suggestWarmups(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        ramp: WarmupRules,
        newId: () -> LocalId,
    ): WorkoutDraft =
        draft.onExercise(exerciseId) { exercise ->
            val reps = exercise.kind == ExerciseKind.Strength && exercise.measure == ExerciseMeasure.Reps
            val working = exercise.sets.firstOrNull { !it.done && !it.warmup && !it.usesStopwatch }?.weightKg
            val steps = if (reps) ramp.ramp(working) else emptyList()
            if (steps.isEmpty()) {
                exercise
            } else {
                val warmups =
                    steps.map { step ->
                        DraftSet(newId(), step.reps, step.weightKg, ramp.restSeconds, false, null, true, null)
                    }
                val doneWarmups = exercise.sets.filter { it.warmup && it.done }
                exercise.copy(sets = doneWarmups + warmups + exercise.sets.filterNot { it.warmup })
            }
        }

    /** Turns a set into a warm-up or back and moves it to the end of the warm-ups. Cardio sets: no-op. */
    fun toggleWarmup(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        setId: LocalId,
    ): WorkoutDraft =
        draft.onExercise(exerciseId) { exercise ->
            val set = exercise.sets.firstOrNull { it.id == setId }
            if (set == null || set.cardio != null) {
                exercise
            } else {
                val rest = exercise.sets.filterNot { it.id == setId }
                val position = rest.indexOfLast { it.warmup } + 1
                exercise.copy(sets = rest.take(position) + set.copy(warmup = !set.warmup) + rest.drop(position))
            }
        }

    /**
     * Port of `WorkoutDraft.swapExercise` on iOS (issue #276). Only the same set mode swaps
     * ([ExerciseMode]); bike never does. Done sets stay with the original entry; the open sets move
     * to a new entry that keeps the superset number while the done part leaves the group. A running
     * stopwatch follows its set, and swapping back merges into the original entry and clears the
     * replaced marker. The plan, template, or program is not touched.
     */
    fun swapExercise(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        exercise: Exercise,
        newId: () -> LocalId,
    ): WorkoutDraft {
        val index = draft.exercises.indexOfFirst { it.id == exerciseId }
        val original = draft.exercises.getOrNull(index)
        return when {
            original == null || original.exerciseId == exercise.id -> draft
            !exercise.canSwapWith(original) -> draft
            original.sets.all { it.done } -> draft
            original.replacesExerciseId == exercise.id ->
                mergedBack(draft, index, original, exercise) ?: split(draft, index, original, exercise, newId)
            original.sets.none { it.done } -> replacedInPlace(draft, index, original, exercise)
            else -> split(draft, index, original, exercise, newId)
        }
    }

    private fun replacedInPlace(
        draft: WorkoutDraft,
        index: Int,
        original: DraftExercise,
        exercise: Exercise,
    ): WorkoutDraft {
        val replaced =
            original.copy(
                exerciseId = exercise.id,
                name = exercise.displayName,
                kind = exercise.kind,
                measure = exercise.measure,
                sets = original.sets.map { it.withoutCarriedWeight() },
                equipment = exercise.equipment,
                replacesExerciseId = original.replacesExerciseId?.takeUnless { it == exercise.id },
            )
        return draft.copy(
            exercises = draft.exercises.mapIndexed { i, entry -> if (i == index) replaced else entry },
        )
    }

    /**
     * Swaps a moved entry back to the exercise it replaced: its sets return to the done original,
     * done sets in front, and the merged entry takes the moved entry's slot in the group, so the
     * original round order comes back (issue #298). The marker goes away. Null when that entry is
     * gone.
     */
    private fun mergedBack(
        draft: WorkoutDraft,
        index: Int,
        original: DraftExercise,
        exercise: Exercise,
    ): WorkoutDraft? {
        val target =
            (0 until index).lastOrNull {
                draft.exercises[it].exerciseId == exercise.id && draft.exercises[it].sets.all { set -> set.done }
            } ?: return null
        val done = draft.exercises[target]
        val merged =
            done.copy(
                sets = done.sets + original.sets.map { it.withoutCarriedWeight() },
                superset = original.superset ?: done.superset,
                equipment = exercise.equipment,
                roundOffset = done.roundOffset,
                replacesExerciseId = null,
            )
        val exercises = draft.exercises.toMutableList()
        exercises.removeAt(target)
        exercises[index - 1] = merged
        val stopwatch = draft.stopwatch
        val followed =
            if (stopwatch != null && original.sets.any { it.id == stopwatch.setId }) {
                stopwatch.copy(exerciseId = merged.id)
            } else {
                stopwatch
            }
        return draft.copy(exercises = exercises, stopwatch = followed)
    }

    /**
     * Done sets move to the front of the superset run, plain, so the group stays contiguous and at
     * most four members (the server's rule); the open ones take the swapped member's slot with the
     * number.
     */
    private fun split(
        draft: WorkoutDraft,
        index: Int,
        original: DraftExercise,
        exercise: Exercise,
        newId: () -> LocalId,
    ): WorkoutDraft {
        val open = original.sets.filterNot { it.done }.map { it.withoutCarriedWeight() }
        val moved =
            DraftExercise(
                id = newId(),
                exerciseId = exercise.id,
                name = exercise.displayName,
                kind = exercise.kind,
                measure = exercise.measure,
                notes = original.notes,
                sets = open,
                superset = original.superset,
                equipment = exercise.equipment,
                roundOffset = original.roundOffset + original.sets.count { it.done && !it.warmup },
                replacesExerciseId = original.exerciseId,
            )
        val done =
            original.copy(
                sets = original.sets.filter { it.done },
                superset = null,
            )
        val first = SupersetLinking.run(draft.exercises.map { it.superset }, index).first()
        val exercises =
            buildList {
                addAll(draft.exercises.take(first))
                add(done)
                addAll(draft.exercises.subList(first, index))
                add(moved)
                addAll(draft.exercises.drop(index + 1))
            }
        val stopwatch = draft.stopwatch
        val followed =
            if (stopwatch != null && open.any { it.id == stopwatch.setId }) {
                stopwatch.copy(exerciseId = moved.id)
            } else {
                stopwatch
            }
        return draft.copy(exercises = exercises, stopwatch = followed)
    }

    private fun WorkoutDraft.withNumbers(numbers: List<Int?>): WorkoutDraft =
        copy(exercises = exercises.mapIndexed { i, exercise -> exercise.copy(superset = numbers[i]) })

    private fun WorkoutDraft.onExercise(
        exerciseId: LocalId,
        change: (DraftExercise) -> DraftExercise,
    ): WorkoutDraft {
        if (exercises.none { it.id == exerciseId }) return this
        val changed = exercises.map { if (it.id == exerciseId) change(it) else it }
        return if (changed == exercises) this else copy(exercises = changed)
    }
}
