package dev.stammkneipe.makarra.model

/** Where an exercise can move in the live workout; a superset moves as one block. */
enum class ExerciseMove {
    Top,
    Up,
    Down,
}

/** Server caps per exercise entry (`src/set-schemas.ts`): at most 10 warm-ups and 100 work sets. */
const val MAX_WORK_SETS = 100
const val MAX_WARMUP_SETS = 10

/** Rest bounds and step of "Pause ändern" and the server's `rest_seconds` range (0…900). */
const val REST_MIN_SECONDS = 0
const val REST_MAX_SECONDS = 900
const val REST_STEP_SECONDS = 15

/** Default rest for a new work set without one, matching the reducer and iOS `WorkoutDraft`. */
const val DEFAULT_REST_SECONDS = 120

private const val MAX_SUPERSET_NUMBER = 15

/** The working weight a ramp builds up to: the first open work set's weight. */
fun workingWeight(exercise: DraftExercise): Double? {
    val openWork = exercise.sets.firstOrNull { !it.done && !it.warmup && it.cardio == null }
    return openWork?.weightKg
}

/** Whether "Aufwärmen vorschlagen" has a non-empty ramp for this exercise. */
fun canSuggestWarmups(
    exercise: DraftExercise,
    ramp: WarmupRules = DefaultWarmupRules,
): Boolean =
    exercise.kind == ExerciseKind.Strength &&
        exercise.measure == ExerciseMeasure.Reps &&
        exercise.sets.none { it.cardio != null } &&
        ramp.ramp(workingWeight(exercise)).isNotEmpty()

/** The rest the next open work set brings, for the "Pause ändern" dialog. */
fun restSecondsOf(exercise: DraftExercise): Int =
    exercise.sets.firstOrNull { !it.done && !it.warmup }?.restSeconds
        ?: exercise.sets.lastOrNull()?.restSeconds
        ?: DEFAULT_REST_SECONDS

/** True when [exercise] is cardio (kind cardio or any cardio set); it has no sets to add and no rest. */
fun DraftExercise.isCardioEntry(): Boolean = kind == ExerciseKind.Cardio || sets.any { it.cardio != null }

/** True when a timed strength exercise holds seconds instead of counting reps. */
fun DraftExercise.isTimedEntry(): Boolean {
    val timedMeasure = measure == ExerciseMeasure.Time
    return !isCardioEntry() && (timedMeasure || sets.any { it.holdSeconds != null })
}

/** The previous work set before [setId] in its exercise; null for the first work set, a warm-up, or cardio. */
fun previousWorkSet(
    exercise: DraftExercise,
    setId: LocalId,
): DraftSet? {
    val work = exercise.sets.filter { !it.warmup && it.cardio == null }
    val position = work.indexOfFirst { it.id == setId }
    return if (position > 0) work[position - 1] else null
}

/** True when "Wie Satz davor" would change this open set: a work set before it differs in reps or weight. */
fun canCopyPrevious(
    draft: WorkoutDraft,
    exerciseId: LocalId,
    setId: LocalId,
): Boolean {
    val exercise = draft.exercises.firstOrNull { it.id == exerciseId }
    val set = exercise?.sets?.firstOrNull { it.id == setId }
    val previous = if (exercise != null) previousWorkSet(exercise, setId) else null
    if (set == null || previous == null) return false
    return !set.done && (previous.reps != set.reps || previous.weightKg != set.weightKg)
}

/** Whether the exercise can move in [move]; a superset moves as its whole block. */
fun canMoveExercise(
    draft: WorkoutDraft,
    exerciseId: LocalId,
    move: ExerciseMove,
): Boolean {
    val index = draft.exercises.indexOfFirst { it.id == exerciseId }
    return index != -1 && ExerciseOrder.moved(draft.exercises, index, move) != null
}

/** Port of `ExerciseOrder` in `ios/Shared/WorkoutFlow.swift`: supersets move as blocks, never split. */
internal object ExerciseOrder {
    data class Reordered(
        val order: List<Int>,
        val supersets: List<Int?>,
    )

    fun moved(
        exercises: List<DraftExercise>,
        at: Int,
        move: ExerciseMove,
    ): Reordered? {
        val blocks = DefaultWatchFlow.blocks(exercises)
        val from = blocks.indexOfFirst { at in it }
        if (at !in exercises.indices || from == -1) return null
        val gap =
            when (move) {
                ExerciseMove.Top -> 0
                ExerciseMove.Up -> from - 1
                ExerciseMove.Down -> from + 2
            }
        return placed(exercises, blocks, from, gap)
    }

    /** A drag of the entry at [source] to before [destination], in `List.onMove` offsets. */
    fun dropped(
        exercises: List<DraftExercise>,
        source: Int,
        destination: Int,
    ): Reordered? {
        val blocks = DefaultWatchFlow.blocks(exercises)
        val from = blocks.indexOfFirst { source in it }
        return if (source !in exercises.indices || from == -1) {
            null
        } else {
            placed(exercises, blocks, from, blocks.count { (it.firstOrNull() ?: 0) < destination })
        }
    }

    private fun placed(
        exercises: List<DraftExercise>,
        blocks: List<List<Int>>,
        from: Int,
        gap: Int,
    ): Reordered? {
        val beforeOrAfter = gap == from || gap == from + 1
        if (gap !in 0..blocks.size || beforeOrAfter) return null
        val next = blocks.toMutableList()
        val block = next.removeAt(from)
        next.add(if (gap > from) gap - 1 else gap, block)
        return numbers(next, exercises)?.let { Reordered(next.flatten(), it) }
    }

    private fun numbers(
        blocks: List<List<Int>>,
        exercises: List<DraftExercise>,
    ): List<Int?>? {
        val used = exercises.mapNotNull { it.superset }.toMutableSet()
        val out = mutableListOf<Int?>()
        for (block in blocks) {
            var numbers = block.map { exercises[it].superset }
            val first = numbers.firstOrNull()
            val previous = out.lastOrNull()
            if (first != null && previous != null && first == previous) {
                if (block.size == 1) {
                    numbers = listOf(null)
                } else {
                    val fresh = (1..MAX_SUPERSET_NUMBER).firstOrNull { it !in used } ?: return null
                    used.add(fresh)
                    numbers = List(block.size) { fresh }
                }
            }
            out += numbers
        }
        return out
    }

    fun apply(
        exercises: List<DraftExercise>,
        reordered: Reordered,
    ): List<DraftExercise> =
        reordered.order.mapIndexed { position, index ->
            exercises[index].copy(superset = reordered.supersets[position])
        }
}
