package dev.stammkneipe.makarra.model

/**
 * What the floating button under the live workout does. Port of `FloatingAction` in
 * `ios/Makarra/Features/Training/FloatingAction.swift` (#227): it walks the sets in [DefaultWatchFlow] order
 * and only finishes once no set is open, so a stray tap mid-workout checks off a set instead of ending it.
 */
sealed interface FloatingAction {
    /** Checks off the next open rep set at [path]. */
    data class CompleteNext(
        val target: SetTarget,
        val path: SetPath,
    ) : FloatingAction

    /** The next open set at [path] is a hold or cardio set: start its stopwatch. */
    data class StartStopwatch(
        val target: SetTarget,
        val path: SetPath,
    ) : FloatingAction

    /** A stopwatch runs: stop it, which checks its set off. */
    data object StopStopwatch : FloatingAction

    /** Every set is done and a work set is among them: "Training beenden", behind a confirmation. */
    data object Finish : FloatingAction

    /** Nothing open and nothing to save, as in an empty workout or one with only warm-ups done. */
    data object None : FloatingAction
}

/** The bar's action for [this] draft; a running stopwatch wins over the next open set. */
val WorkoutDraft.floatingAction: FloatingAction
    get() {
        if (stopwatch != null) return FloatingAction.StopStopwatch
        val path =
            DefaultWatchFlow.nextOpenSet(exercises)
                ?: return if (canFinish) FloatingAction.Finish else FloatingAction.None
        val exercise = exercises[path.exercise]
        val set = exercise.sets[path.set]
        val target = SetTarget(exercise.id, set.id)
        return if (set.usesStopwatch) {
            FloatingAction.StartStopwatch(target, path)
        } else {
            FloatingAction.CompleteNext(target, path)
        }
    }

/** Sets not yet checked off, warm-ups included, for "Noch 3 Sätze offen". */
val WorkoutDraft.openSetCount: Int
    get() = exercises.sumOf { exercise -> exercise.sets.count { !it.done } }

/** Sets checked off, warm-ups included, for "2 von 6 Sätzen erledigt". */
val WorkoutDraft.doneSetCount: Int
    get() = exercises.sumOf { exercise -> exercise.sets.count { it.done } }

/** A workout can be posted once a work set is done; warm-ups alone are nothing to save (iOS `canFinish`). */
val WorkoutDraft.canFinish: Boolean
    get() = exercises.any { exercise -> exercise.sets.any { it.done && !it.warmup } }

/**
 * The heaviest weight `GET /api/exercises/{id}/progression` suggests, or null without one
 * (iOS `suggestedWeightKg`).
 */
val Progression.suggestedWeightKg: Double?
    get() =
        when (this) {
            is Progression.NoHistory -> null
            is Progression.AddWeight -> weightKg
            is Progression.AddReps -> weightKg
            is Progression.Repeat -> sets.maxOfOrNull { it.weightKg }
        }

/** Server range of a set's `weight_kg` (`liftSchema` in src/set-schemas.ts, iOS `WeightInput.range`). */
private const val PREFILL_MAX_KG = 500.0
private val PREFILL_RANGE = 0.0..PREFILL_MAX_KG

/**
 * Port of `WorkoutDraft.exercisesNeedingWeight` (#125): reps exercises whose open work sets all lack a weight
 * and none is done. Cardio and holds are left out.
 */
val WorkoutDraft.exercisesNeedingWeight: List<DraftExercise>
    get() =
        exercises.filter { exercise ->
            val work = exercise.sets.filter { !it.warmup }
            !exercise.isCardioEntry() &&
                !exercise.isTimedEntry() &&
                work.isNotEmpty() &&
                work.all { !it.done && it.weightKg == null }
        }

/**
 * Port of `WorkoutDraft.prefill(exerciseID:weightKg:)`: writes [weightKg] into the open work sets of the entry
 * [exerciseId] that have no weight. A weight typed meanwhile wins; 0 kg (bodyweight history) or a value outside
 * the server range fills nothing. [catalogId] guards a swap in between: the hint was for that catalog id.
 */
fun WorkoutDraft.prefill(
    exerciseId: LocalId,
    catalogId: String,
    weightKg: Double,
): WorkoutDraft {
    if (weightKg <= 0.0 || weightKg !in PREFILL_RANGE) return this
    return copy(
        exercises =
            exercises.map { exercise ->
                if (exercise.id != exerciseId || exercise.exerciseId != catalogId) {
                    exercise
                } else {
                    exercise.copy(
                        sets =
                            exercise.sets.map { set ->
                                val fill = !set.done && !set.warmup && set.cardio == null && set.weightKg == null
                                if (fill) set.copy(weightKg = weightKg) else set
                            },
                    )
                }
            },
    )
}
