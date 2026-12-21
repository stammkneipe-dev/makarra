package dev.stammkneipe.makarra.model

import java.time.Duration
import java.time.Instant
import kotlin.math.roundToLong

/** Port of `WorkoutFlow` in `ios/Shared/WorkoutFlow.swift` and the snapshot in `PhoneWatchLink.swift`. */
object DefaultWatchFlow : WatchFlow {
    /** Superset members are lettered A–D, so a group has at most four (ADR-012). */
    private val letters = listOf("A", "B", "C", "D")

    /** A snapshot lists this many open sets at most, so it stays far below the Data Layer limits. */
    private const val MAX_STEPS = 60

    /**
     * Exercise indexes in workout order, one block per plain exercise and one per superset: a run of
     * adjacent strength exercises with the same number. A lone number is a plain exercise.
     */
    override fun blocks(exercises: List<DraftExercise>): List<List<Int>> {
        val blocks = mutableListOf<MutableList<Int>>()
        exercises.forEachIndexed { index, exercise ->
            val last = blocks.lastOrNull()
            if (last != null && joins(exercise, last, exercises)) last.add(index) else blocks.add(mutableListOf(index))
        }
        return blocks
    }

    /**
     * Plain exercise: its first open set, warm-ups in front. Superset: the members' open warm-ups in
     * order, then round by round each member that still has an open r-th work set.
     */
    override fun nextOpenSet(exercises: List<DraftExercise>): SetPath? =
        blocks(exercises).firstNotNullOfOrNull { Rounds.nextOpenSet(it, exercises) }

    /**
     * [path] is already marked done. In a superset a round rests only once no member has its round's
     * work set open; the rest is that of the set that closed the round.
     */
    override fun after(
        path: SetPath,
        exercises: List<DraftExercise>,
    ): AfterSet {
        val set = exercises.getOrNull(path.exercise)?.sets?.getOrNull(path.set) ?: return AfterSet.Rest(0)
        val round = Rounds.roundOf(exercises[path.exercise], path.set)
        val workSet = set.cardio == null && !set.warmup
        val members = group(path.exercise, exercises).orEmpty()
        val open = workSet && round != null && members.any { Rounds.isOpen(exercises[it], round) }
        return if (open) AfterSet.Next else AfterSet.Rest(set.restSeconds)
    }

    override fun label(
        path: SetPath,
        exercises: List<DraftExercise>,
    ): String? {
        val group = group(path.exercise, exercises)
        val round = exercises.getOrNull(path.exercise)?.let { Rounds.roundOf(it, path.set) }
        return if (group == null || round == null) null else letters[group.indexOf(path.exercise)] + (round + 1)
    }

    override fun snapshot(
        draft: WorkoutDraft,
        applied: List<String>,
        heartRateBpm: Int?,
    ): WatchSnapshot {
        val steps = steps(draft.exercises)
        val running =
            draft.stopwatch
                ?.takeIf { stopwatch -> draft.exercises.any { it.id == stopwatch.exerciseId } }
                ?.let { WatchStopwatch(it.exerciseId, it.setId, it.startedAt, it.targetSeconds) }
        val restEndsAt =
            when (val rest = draft.rest) {
                RestState.Idle -> null
                is RestState.Running -> rest.endsAt
            }
        return WatchSnapshot(
            title = draft.title,
            next = steps.firstOrNull()?.set,
            restEndsAt = restEndsAt,
            setsDone = draft.exercises.sumOf { exercise -> exercise.sets.count { it.done } },
            setsTotal = draft.exercises.sumOf { it.sets.size },
            clientRequestId = draft.clientRequestId,
            recorder = draft.recorder,
            steps = steps,
            applied = applied,
            stopwatch = running,
            heartRateBpm = heartRateBpm,
            ended = null,
        )
    }

    /** A strength exercise with the same number as the block's last one joins it, up to four members. */
    private fun joins(
        exercise: DraftExercise,
        block: List<Int>,
        exercises: List<DraftExercise>,
    ): Boolean {
        val previous = exercises[block.last()]
        val sameNumber = exercise.superset != null && previous.superset == exercise.superset
        val bothStrength = exercise.isStrength && previous.isStrength
        return sameNumber && bothStrength && block.size < letters.size
    }

    /** The open sets in the order "Erledigt" checks them off, each with what checking it off starts. */
    private fun steps(start: List<DraftExercise>): List<WatchStep> {
        var exercises = start
        val steps = mutableListOf<WatchStep>()
        while (steps.size < MAX_STEPS) {
            val path = nextOpenSet(exercises) ?: break
            val set = nextSet(path, exercises)
            exercises = exercises.withSet(path) { it.copy(done = true) }
            steps.add(WatchStep(set, after(path, exercises)))
        }
        return steps
    }

    /**
     * `heading` is "A1 Bankdrücken" in a superset round, else the name. `label` is "Aufwärmen 1" or
     * "Satz 2", the German source strings of iOS, counted by position in the warm-up or work group.
     */
    private fun nextSet(
        path: SetPath,
        exercises: List<DraftExercise>,
    ): WatchNextSet {
        val exercise = exercises[path.exercise]
        val set = exercise.sets[path.set]
        val number = exercise.sets.filter { it.warmup == set.warmup }.indexOfFirst { it.id == set.id } + 1
        return WatchNextSet(
            target = SetTarget(exercise.id, set.id),
            heading = label(path, exercises)?.let { "$it ${exercise.name}" } ?: exercise.name,
            label = if (set.warmup) "Aufwärmen $number" else "Satz $number",
            reps = set.reps,
            weightKg = set.weightKg,
            warmup = set.warmup,
            cardio = set.cardio != null,
            timed = set.holdSeconds != null,
            targetSeconds = set.targetSeconds,
        )
    }

    /** The superset holding the exercise, null when it is plain. */
    private fun group(
        exercise: Int,
        exercises: List<DraftExercise>,
    ): List<Int>? = blocks(exercises).firstOrNull { it.size > 1 && exercise in it }
}

/** Superset rounds inside one block of [DefaultWatchFlow.blocks]. Round r is each member's r-th work set. */
private object Rounds {
    fun workSets(exercise: DraftExercise): List<Int> = exercise.sets.indices.filter { !exercise.sets[it].warmup }

    /** The round of a work set, null for a warm-up or a missing set. A swap's offset keeps rounds aligned. */
    fun roundOf(
        exercise: DraftExercise,
        set: Int,
    ): Int? = workSets(exercise).indexOf(set).takeIf { it != -1 }?.plus(exercise.roundOffset)

    /** True when the exercise has a work set in [round] that is not done; the offset keeps rounds aligned. */
    fun isOpen(
        exercise: DraftExercise,
        round: Int,
    ): Boolean {
        val work = workSets(exercise)
        val index = round - exercise.roundOffset
        return index in work.indices && !exercise.sets[work[index]].done
    }

    fun nextOpenSet(
        block: List<Int>,
        exercises: List<DraftExercise>,
    ): SetPath? {
        if (block.size == 1) return firstOpen(block.first(), exercises) { true }
        return block.firstNotNullOfOrNull { firstOpen(it, exercises) { set -> set.warmup } }
            ?: nextRoundSet(block, exercises)
    }

    private fun firstOpen(
        member: Int,
        exercises: List<DraftExercise>,
        matches: (DraftSet) -> Boolean,
    ): SetPath? =
        exercises[member]
            .sets
            .indexOfFirst { !it.done && matches(it) }
            .takeIf { it != -1 }
            ?.let { SetPath(member, it) }

    private fun nextRoundSet(
        block: List<Int>,
        exercises: List<DraftExercise>,
    ): SetPath? {
        val rounds = block.maxOfOrNull { workSets(exercises[it]).size + exercises[it].roundOffset } ?: 0
        for (round in 0 until rounds) {
            val member = block.firstOrNull { isOpen(exercises[it], round) } ?: continue
            return SetPath(member, workSets(exercises[member])[round - exercises[member].roundOffset])
        }
        return null
    }
}

/**
 * PLAN.md section 5. Pure: [reduce] reads no clock but `at`. [newId] makes the exercise and set ids of
 * [fromPlan]; tests pass a counter.
 */
@Suppress("TooManyFunctions") // One override per WorkoutReducer method, one helper per command.
class DefaultWorkoutReducer(
    private val flow: WatchFlow = DefaultWatchFlow,
    private val newId: () -> LocalId = LocalId::random,
) : WorkoutReducer {
    override fun reduce(
        draft: WorkoutDraft,
        command: WorkoutCommand,
        at: Instant,
    ): ReduceResult =
        when (command) {
            is WorkoutCommand.ToggleSet -> toggle(draft, command, at)
            is WorkoutCommand.EditSet -> edit(draft, command)
            is WorkoutCommand.EditSetEffort -> editEffort(draft, command)
            is WorkoutCommand.RemoveSet -> remove(draft, command)
            is WorkoutCommand.CompleteSet -> complete(draft, command, at)
            is WorkoutCommand.StartStopwatch -> startStopwatch(draft, command, at)
            WorkoutCommand.CompleteStopwatch -> completeStopwatch(draft, at)
            WorkoutCommand.SkipRest -> ReduceResult(draft.copy(rest = RestState.Idle), WorkoutEffect.RestSkipped)
            WorkoutCommand.Finish ->
                ReduceResult(draft, newWorkout(draft)?.let(WorkoutEffect::ReadyToPost) ?: WorkoutEffect.FinishRefused)
            WorkoutCommand.Discard -> ReduceResult(draft, WorkoutEffect.Discarded)
            WorkoutCommand.MarkPosted -> ReduceResult(draft, WorkoutEffect.DraftCleared)
        }

    override fun newWorkout(draft: WorkoutDraft): NewStrengthSession? = SessionBody.of(draft)

    override fun fromPlan(
        plan: Plan,
        performedOn: CalendarDate,
        clientRequestId: String,
        at: Instant,
    ): WorkoutDraft =
        WorkoutDraft(
            clientRequestId = clientRequestId,
            planId = plan.id,
            title = plan.title,
            performedOn = performedOn,
            exercises = plan.exercises.map { PlanCopy.exercise(it, newId) },
            rest = RestState.Idle,
            startedAt = at,
            recorder = HealthRecorder.Off,
            stopwatch = null,
        )

    override fun free(
        performedOn: CalendarDate,
        clientRequestId: String,
        title: String,
        at: Instant,
    ): WorkoutDraft =
        WorkoutDraft(
            clientRequestId = clientRequestId,
            planId = null,
            title = title,
            performedOn = performedOn,
            exercises = emptyList(),
            rest = RestState.Idle,
            startedAt = at,
            recorder = HealthRecorder.Off,
            stopwatch = null,
        )

    override fun addExercise(
        draft: WorkoutDraft,
        exercise: Exercise,
    ): WorkoutDraft {
        if (exercise.kind == ExerciseKind.Bike) return draft
        val timed = exercise.kind == ExerciseKind.Strength && exercise.measure == ExerciseMeasure.Time
        val cardio = exercise.kind == ExerciseKind.Cardio
        val starter =
            DraftSet(
                id = newId(),
                reps = if (timed || cardio) 1 else STARTER_REPS,
                weightKg = null,
                restSeconds = DEFAULT_REST_SECONDS,
                done = false,
                cardio = if (cardio) CardioInterval(STARTER_CARDIO_SECONDS, null, null) else null,
                warmup = false,
                holdSeconds = if (timed) STARTER_HOLD_SECONDS else null,
            )
        val added =
            DraftExercise(
                id = newId(),
                exerciseId = exercise.id,
                name = exercise.displayName,
                kind = exercise.kind,
                measure = exercise.measure,
                notes = null,
                sets = listOf(starter),
                superset = null,
                equipment = exercise.equipment,
            )
        return draft.copy(exercises = draft.exercises + added)
    }

    override fun linkWithNext(
        draft: WorkoutDraft,
        exerciseId: LocalId,
    ): WorkoutDraft = LiveEdits.linkWithNext(draft, exerciseId)

    override fun unlink(
        draft: WorkoutDraft,
        exerciseId: LocalId,
    ): WorkoutDraft = LiveEdits.unlink(draft, exerciseId)

    override fun suggestWarmups(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        ramp: WarmupRules,
    ): WorkoutDraft = LiveEdits.suggestWarmups(draft, exerciseId, ramp, newId)

    override fun toggleWarmup(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        setId: LocalId,
    ): WorkoutDraft = LiveEdits.toggleWarmup(draft, exerciseId, setId)

    override fun addWorkSet(
        draft: WorkoutDraft,
        exerciseId: LocalId,
    ): WorkoutDraft = LiveMenuEdits.addWorkSet(draft, exerciseId, newId)

    override fun addWarmupSet(
        draft: WorkoutDraft,
        exerciseId: LocalId,
    ): WorkoutDraft = LiveMenuEdits.addWarmupSet(draft, exerciseId, newId)

    override fun setRest(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        seconds: Int,
    ): WorkoutDraft = LiveMenuEdits.setRest(draft, exerciseId, seconds)

    override fun copyPrevious(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        setId: LocalId,
    ): WorkoutDraft = LiveMenuEdits.copyPrevious(draft, exerciseId, setId)

    override fun moveExercise(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        move: ExerciseMove,
    ): WorkoutDraft = LiveMenuEdits.moveExercise(draft, exerciseId, move)

    override fun swapExercise(
        draft: WorkoutDraft,
        exerciseId: LocalId,
        exercise: Exercise,
    ): WorkoutDraft = LiveEdits.swapExercise(draft, exerciseId, exercise, newId)

    /** Unchecking leaves rest and stopwatch alone, like iOS. An open stopwatch set is checked off by stopping it. */
    private fun toggle(
        draft: WorkoutDraft,
        command: WorkoutCommand.ToggleSet,
        at: Instant,
    ): ReduceResult =
        draft.onSet(command.exerciseId, command.setId) { path, set ->
            when {
                set.done -> ReduceResult(draft.withSet(path) { it.copy(done = false) }, WorkoutEffect.None)
                set.usesStopwatch -> unchanged(draft)
                else -> {
                    val performed = SetBaseline(set.reps, set.weightKg)
                    val done = draft.withSet(path) { it.copy(done = true) }
                    val carried = SetCarry.carryForward(done, path, set.baseline ?: performed, performed)
                    afterSet(carried, path, at)
                }
            }
        }

    /** The first edit keeps the set's old values as its baseline, so a later completion can carry them. */
    private fun edit(
        draft: WorkoutDraft,
        command: WorkoutCommand.EditSet,
    ): ReduceResult =
        draft.onSet(command.exerciseId, command.setId) { path, set ->
            if (set.done) {
                unchanged(draft)
            } else {
                val edited =
                    draft.withSet(path) {
                        if (it.reps == command.reps && it.weightKg == command.weightKg) {
                            it
                        } else {
                            it.copy(
                                reps = command.reps,
                                weightKg = command.weightKg,
                                baseline = it.baseline ?: SetBaseline(it.reps, it.weightKg),
                            )
                        }
                    }
                ReduceResult(edited, WorkoutEffect.None)
            }
        }

    /** A set gone is an edit, not an ending: rest, supersets and the other sets stay. */
    private fun remove(
        draft: WorkoutDraft,
        command: WorkoutCommand.RemoveSet,
    ): ReduceResult {
        val removed = LiveMenuEdits.removeSet(draft, command.exerciseId, command.setId)
        return ReduceResult(removed, WorkoutEffect.None)
    }

    private fun editEffort(
        draft: WorkoutDraft,
        command: WorkoutCommand.EditSetEffort,
    ): ReduceResult =
        draft.onSet(command.exerciseId, command.setId) { path, set ->
            if (set.done) {
                unchanged(draft)
            } else {
                val edited =
                    draft.withSet(path) {
                        it.copy(setType = command.setType, rpe = command.rpe, rir = command.rir)
                    }
                ReduceResult(edited, WorkoutEffect.None)
            }
        }

    private fun complete(
        draft: WorkoutDraft,
        command: WorkoutCommand.CompleteSet,
        at: Instant,
    ): ReduceResult =
        draft.onSet(command.exerciseId, command.setId) { path, set ->
            if (set.done) {
                unchanged(draft)
            } else {
                val done =
                    draft.withSet(path) { it.copy(reps = command.reps, weightKg = command.weightKg, done = true) }
                val performed = SetBaseline(command.reps, command.weightKg)
                val target = set.baseline ?: SetBaseline(set.reps, set.weightKg)
                afterSet(SetCarry.carryForward(done, path, target, performed), path, at)
            }
        }

    private fun startStopwatch(
        draft: WorkoutDraft,
        command: WorkoutCommand.StartStopwatch,
        at: Instant,
    ): ReduceResult =
        draft.onSet(command.exerciseId, command.setId) { _, set ->
            if (draft.stopwatch != null || set.done || !set.usesStopwatch) {
                unchanged(draft)
            } else {
                val target = set.targetSeconds
                val stopwatch = Stopwatch(command.exerciseId, command.setId, at, target, cued = false)
                ReduceResult(
                    draft.copy(rest = RestState.Idle, stopwatch = stopwatch),
                    WorkoutEffect.StopwatchStarted(command.setId, at, target),
                )
            }
        }

    /** Writes the counted seconds into the hold or the cardio interval, checks the set off, then rests. */
    private fun completeStopwatch(
        draft: WorkoutDraft,
        at: Instant,
    ): ReduceResult {
        val running = draft.stopwatch ?: return unchanged(draft)
        val seconds = elapsedSeconds(running.startedAt, at)
        return draft.onSet(running.exerciseId, running.setId) { path, _ ->
            val stopped =
                draft.copy(stopwatch = null).withSet(path) { set ->
                    val cardio = set.cardio
                    when {
                        set.holdSeconds != null -> set.copy(holdSeconds = seconds, done = true)
                        cardio != null -> set.copy(cardio = cardio.copy(durationS = seconds), done = true)
                        else -> set.copy(done = true)
                    }
                }
            afterSet(stopped, path, at)
        }
    }

    /**
     * The one after-set rule, for ToggleSet, CompleteSet and CompleteStopwatch. [path] is already done
     * in [draft]. Inside an open superset round no rest runs. Otherwise the set's rest runs; a work set
     * with 0 stored gets [DEFAULT_REST_SECONDS], a warm-up with 0 stays idle.
     */
    private fun afterSet(
        draft: WorkoutDraft,
        path: SetPath,
        at: Instant,
    ): ReduceResult {
        val warmup = draft.exercises[path.exercise].sets[path.set].warmup
        val seconds =
            when (val after = flow.after(path, draft.exercises)) {
                AfterSet.Next -> 0
                is AfterSet.Rest -> if (after.seconds == 0 && !warmup) DEFAULT_REST_SECONDS else after.seconds
            }
        if (seconds <= 0) return ReduceResult(draft.copy(rest = RestState.Idle), WorkoutEffect.None)
        val endsAt = at.plusSeconds(seconds.toLong())
        return ReduceResult(
            draft.copy(rest = RestState.Running(endsAt, seconds)),
            WorkoutEffect.RestStarted(endsAt, seconds),
        )
    }

    private companion object {
        const val DEFAULT_REST_SECONDS = 120

        /** The one open set [addExercise] starts with (issue #155). */
        const val STARTER_REPS = 8
        const val STARTER_HOLD_SECONDS = 30
        const val STARTER_CARDIO_SECONDS = 300

        /** What the API stores for one set. */
        const val MAX_STOPWATCH_SECONDS = 36_000L
        const val MILLIS_PER_SECOND = 1000.0

        /** Whole seconds from [start] to [end], half up, within 1…36000. */
        fun elapsedSeconds(
            start: Instant,
            end: Instant,
        ): Int =
            (Duration.between(start, end).toMillis() / MILLIS_PER_SECOND)
                .roundToLong()
                .coerceIn(1L, MAX_STOPWATCH_SECONDS)
                .toInt()
    }
}

/** A plan exercise as an open draft exercise. Port of `WorkoutDraft.from(plan:)` on iOS. */
private object PlanCopy {
    /** ADR-016: a planned hold without `duration_s` is 30 s. */
    private const val DEFAULT_HOLD_SECONDS = 30

    /**
     * A plan exercise carries its measure, not its kind. Like iOS, `duration_s` on a reps exercise is a
     * cardio target, and an exercise with a cardio target is a cardio exercise.
     */
    fun exercise(
        exercise: PlanExercise,
        newId: () -> LocalId,
    ): DraftExercise {
        val timed = exercise.exerciseMeasure == ExerciseMeasure.Time
        val sets = (exercise.warmupSets + exercise.sets).map { set(it, timed, newId()) }
        return DraftExercise(
            id = newId(),
            exerciseId = exercise.exerciseId,
            name = exercise.exerciseDisplayName,
            kind = if (sets.any { it.cardio != null }) ExerciseKind.Cardio else ExerciseKind.Strength,
            measure = exercise.exerciseMeasure,
            notes = exercise.notes,
            sets = sets,
            superset = exercise.superset,
            equipment = exercise.exerciseEquipment,
        )
    }

    private fun set(
        set: PlanSet,
        timed: Boolean,
        id: LocalId,
    ): DraftSet =
        DraftSet(
            id = id,
            reps = if (timed) 1 else set.reps,
            weightKg = set.weightKg,
            restSeconds = set.restSeconds,
            done = false,
            cardio = if (timed) null else set.durationS?.let { CardioInterval(it, set.level, set.distanceM) },
            warmup = set.warmup,
            holdSeconds = if (timed) set.durationS ?: DEFAULT_HOLD_SECONDS else null,
        )
}

/** The `POST /api/sessions` body of a draft. Port of `WorkoutDraft.newWorkout()` on iOS. */
private object SessionBody {
    /**
     * Done sets only, warm-ups apart from work sets. No weight is bodyweight, 0 kg. A hold goes in as
     * its seconds, a cardio set as its interval, both with reps 1. Null when nothing is done.
     */
    fun of(draft: WorkoutDraft): NewStrengthSession? {
        val exercises = draft.exercises.mapNotNull(::exercise)
        if (exercises.isEmpty()) return null
        return NewStrengthSession(
            clientRequestId = draft.clientRequestId,
            performedOn = draft.performedOn,
            notes = if (draft.planId == null) null else draft.title,
            exercises = exercises,
        )
    }

    private fun exercise(exercise: DraftExercise): NewSessionExercise? {
        val done = exercise.sets.filter { it.done }
        if (done.isEmpty()) return null
        return NewSessionExercise(
            exerciseId = exercise.exerciseId,
            notes = null,
            superset = exercise.superset,
            warmupSets = done.filter { it.warmup }.map(::set),
            sets = done.filterNot { it.warmup }.map(::set),
        )
    }

    private fun set(set: DraftSet): NewSet {
        val cardio = set.cardio
        val hold = set.holdSeconds
        return when {
            hold != null ->
                NewSet(1, set.weightKg ?: 0.0, hold, null, null, set.warmup, set.setType, set.rpe, set.rir)
            cardio != null ->
                NewSet(
                    1,
                    0.0,
                    cardio.durationS,
                    cardio.distanceM,
                    cardio.level,
                    set.warmup,
                    set.setType,
                    set.rpe,
                    set.rir,
                )
            else -> NewSet(set.reps, set.weightKg ?: 0.0, null, null, null, set.warmup, set.setType, set.rpe, set.rir)
        }
    }
}

/** iOS calls this `!isCardio`. A cardio exercise never joins a superset. */
private val DraftExercise.isStrength: Boolean
    get() = kind != ExerciseKind.Cardio && sets.none { it.cardio != null }

/** The exercises with the set at [path] replaced. [path] must exist. */
private fun List<DraftExercise>.withSet(
    path: SetPath,
    change: (DraftSet) -> DraftSet,
): List<DraftExercise> =
    mapIndexed { index, exercise ->
        if (index != path.exercise) {
            exercise
        } else {
            val sets = exercise.sets.mapIndexed { setIndex, set -> if (setIndex == path.set) change(set) else set }
            exercise.copy(sets = sets)
        }
    }

private fun WorkoutDraft.withSet(
    path: SetPath,
    change: (DraftSet) -> DraftSet,
): WorkoutDraft = copy(exercises = exercises.withSet(path, change))

/** Runs [change] on the set the ids name. Ids that name no set are a no-op. */
private fun WorkoutDraft.onSet(
    exerciseId: LocalId,
    setId: LocalId,
    change: (SetPath, DraftSet) -> ReduceResult,
): ReduceResult {
    val path = pathOf(exerciseId, setId) ?: return unchanged(this)
    return change(path, exercises[path.exercise].sets[path.set])
}

private fun WorkoutDraft.pathOf(
    exerciseId: LocalId,
    setId: LocalId,
): SetPath? {
    val exercise = exercises.indexOfFirst { it.id == exerciseId }
    val set = exercises.getOrNull(exercise)?.sets?.indexOfFirst { it.id == setId } ?: -1
    return if (set == -1) null else SetPath(exercise, set)
}

private fun unchanged(draft: WorkoutDraft) = ReduceResult(draft, WorkoutEffect.None)
