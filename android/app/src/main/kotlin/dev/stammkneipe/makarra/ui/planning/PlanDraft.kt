package dev.stammkneipe.makarra.ui.planning
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.NewPlan
import dev.stammkneipe.makarra.model.REST_MAX_SECONDS
import dev.stammkneipe.makarra.model.REST_MIN_SECONDS
import dev.stammkneipe.makarra.model.REST_STEP_SECONDS
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateSet
import dev.stammkneipe.makarra.model.TemplateWeights
import dev.stammkneipe.makarra.model.TemplateWrite
import dev.stammkneipe.makarra.model.Weekday
import dev.stammkneipe.makarra.model.appRequestId

/** "Wann" of iOS `PlanTimingSection`: today, one date, or every week on chosen days (a routine). */
enum class PlanTiming {
    Today,
    Date,
    Weekly,
}

/** Where the exercise list came from. A weekly save of an existing template updates it. */
sealed interface PlanSource {
    data object Fresh : PlanSource

    data class FromTemplate(
        val id: String,
    ) : PlanSource

    /** A suggested starter: saved as a template too, so it shows under Vorlagen next time (iOS `.starter`). */
    data object FromStarter : PlanSource
}

/** What one save sends: a plan for one day, or a routine (a template with weekdays). */
sealed interface PlanRequest {
    /** [starter] is the template a starter is saved as before its plan; null for every other origin. */
    data class Create(
        val body: NewPlan,
        val starter: TemplateWrite? = null,
    ) : PlanRequest

    data class CreateRoutine(
        val write: TemplateWrite,
    ) : PlanRequest

    data class UpdateRoutine(
        val id: String,
        val write: TemplateWrite,
    ) : PlanRequest
}

/**
 * The "Training planen" form, free of Compose like iOS `PlanDraft`. Exercises use the template shape:
 * `PlanCreate` and `TemplateCreate` share one exercise schema. [requestId] is made once per form, so a
 * retried save replays instead of planning twice. [date] is only read for [PlanTiming.Date].
 */
@Suppress("TooManyFunctions") // One operation per editable field, all on the same immutable draft.
data class PlanDraft(
    val origin: PlanSource,
    val title: String,
    val exercises: List<TemplateExercise>,
    val timing: PlanTiming,
    val date: CalendarDate?,
    val weekdays: Set<Weekday>,
    val progressive: Boolean,
    val requestId: String,
) {
    val trimmedTitle: String
        get() = title.trim()

    val canSave: Boolean
        get() {
            val titled = trimmedTitle.isNotEmpty() && trimmedTitle.length <= TITLE_MAX
            val timed =
                when (timing) {
                    PlanTiming.Today -> true
                    PlanTiming.Date -> date != null
                    PlanTiming.Weekly -> weekdays.isNotEmpty() && weekdays.all(Weekdays::isValid)
                }
            return titled && exercises.isNotEmpty() && exercises.size <= EXERCISES_MAX && timed
        }

    /** The request for [today], or null while the form cannot be saved. */
    fun request(today: CalendarDate): PlanRequest? {
        if (!canSave) return null
        val starter = templateWrite(emptyList()).takeIf { origin == PlanSource.FromStarter }
        return when (timing) {
            PlanTiming.Today -> PlanRequest.Create(plan(today), starter)
            PlanTiming.Date -> date?.let { PlanRequest.Create(plan(it), starter) }
            PlanTiming.Weekly -> {
                val write = templateWrite(weekdays.sorted())
                when (val from = origin) {
                    PlanSource.Fresh, PlanSource.FromStarter -> PlanRequest.CreateRoutine(write)
                    is PlanSource.FromTemplate -> PlanRequest.UpdateRoutine(from.id, write)
                }
            }
        }
    }

    private fun templateWrite(days: List<Weekday>) =
        TemplateWrite(
            clientRequestId = "$requestId-template",
            title = trimmedTitle,
            notes = null,
            weekdays = days,
            weights = if (progressive) TemplateWeights.Progressive else TemplateWeights.Fixed,
            paused = false,
            exercises = exercises,
        )

    private fun plan(on: CalendarDate) = NewPlan(requestId, on, trimmedTitle, null, exercises)

    fun add(exercise: Exercise): PlanDraft =
        if (exercise.kind == ExerciseKind.Bike || exercises.size >= EXERCISES_MAX) {
            this
        } else {
            copy(exercises = (exercises + newPlanExercise(exercise)).positioned())
        }

    fun remove(index: Int): PlanDraft {
        val left = exercises.filterIndexed { i, _ -> i != index }
        return copy(exercises = left.positioned().withoutLoneSupersets())
    }

    /** Moves exercise [index] by [delta] places. A superset left with one member is dissolved (ADR-012). */
    fun move(
        index: Int,
        delta: Int,
    ): PlanDraft {
        val target = index + delta
        if (index !in exercises.indices || target !in exercises.indices) return this
        val list = exercises.toMutableList()
        val moved = list.removeAt(index)
        list.add(target, moved)
        return copy(exercises = list.positioned().withoutLoneSupersets())
    }

    /** Sets of exercise [index] by [delta], 1…20; new sets copy the last one. */
    fun sets(
        index: Int,
        delta: Int,
    ): PlanDraft =
        change(index) { exercise ->
            val count = (exercise.sets.size + delta).coerceIn(1, SETS_MAX)
            val last = exercise.sets.last()
            exercise.copy(sets = List(count) { i -> exercise.sets.getOrNull(i) ?: last }.numbered())
        }

    /** Reps of every work set, or seconds of a timed one in 5 s steps. */
    fun target(
        index: Int,
        delta: Int,
    ): PlanDraft =
        change(index) { exercise ->
            exercise.copy(
                sets =
                    exercise.sets.map { set ->
                        val seconds = set.durationS
                        if (seconds != null) {
                            set.copy(durationS = (seconds + delta * HOLD_STEP).coerceIn(HOLD_STEP, HOLD_MAX))
                        } else {
                            set.copy(reps = (set.reps + delta).coerceIn(1, REPS_MAX))
                        }
                    },
            )
        }

    /** Weight of every work set in 2.5 kg steps; below the first step is no weight. */
    fun weight(
        index: Int,
        delta: Int,
    ): PlanDraft =
        change(index) { exercise ->
            exercise.copy(
                sets =
                    exercise.sets.map { set ->
                        val next = ((set.weightKg ?: 0.0) + delta * WEIGHT_STEP).coerceAtMost(WEIGHT_MAX)
                        set.copy(weightKg = next.takeIf { it > 0.0 })
                    },
            )
        }

    /** Rest of every work set in [REST_STEP_SECONDS] steps, [REST_MIN_SECONDS] to [REST_MAX_SECONDS]. */
    fun rest(
        index: Int,
        delta: Int,
    ): PlanDraft =
        change(index) { exercise ->
            exercise.copy(
                sets =
                    exercise.sets.map { set ->
                        set.copy(
                            restSeconds =
                                (set.restSeconds + delta * REST_STEP_SECONDS)
                                    .coerceIn(REST_MIN_SECONDS, REST_MAX_SECONDS),
                        )
                    },
            )
        }

    private fun change(
        index: Int,
        edit: (TemplateExercise) -> TemplateExercise,
    ): PlanDraft {
        val editable = exercises.getOrNull(index)?.sets?.isNotEmpty() == true
        return if (editable) {
            copy(exercises = exercises.mapIndexed { i, exercise -> if (i == index) edit(exercise) else exercise })
        } else {
            this
        }
    }

    companion object {
        /** `title` max length of `PlanCreate`, and its exercise and set caps. */
        const val TITLE_MAX = 120
        const val EXERCISES_MAX = 30
        private const val SETS_MAX = 20
        private const val REPS_MAX = 100
        private const val HOLD_STEP = 5
        private const val HOLD_MAX = 36_000
        private const val WEIGHT_STEP = 2.5
        private const val WEIGHT_MAX = 500.0

        fun empty(
            title: String,
            requestId: String = appRequestId(),
        ): PlanDraft =
            PlanDraft(
                origin = PlanSource.Fresh,
                title = title,
                exercises = emptyList(),
                timing = PlanTiming.Today,
                date = null,
                weekdays = emptySet(),
                progressive = true,
                requestId = requestId,
            )

        /** A starter or the last workout: its exercises under [title], planned for today. */
        fun of(
            origin: PlanSource,
            title: String,
            exercises: List<TemplateExercise>,
            requestId: String = appRequestId(),
        ): PlanDraft = empty(title, requestId).copy(origin = origin, exercises = exercises.positioned())

        /** A routine opens on its weekdays and weights; a plain template opens on today, like iOS. */
        fun from(
            template: Template,
            requestId: String = appRequestId(),
        ): PlanDraft =
            PlanDraft(
                origin = PlanSource.FromTemplate(template.id),
                title = template.title,
                exercises = template.exercises.positioned(),
                timing = if (template.weekdays.isEmpty()) PlanTiming.Today else PlanTiming.Weekly,
                date = null,
                weekdays = template.weekdays.filter(Weekdays::isValid).toSet(),
                progressive = template.weights == TemplateWeights.Progressive,
                requestId = requestId,
            )
    }
}

/** Default targets of a picked exercise, like iOS `PlanItem(exercise:)`: 3 × 8, 3 × 30 s, or one 5-min interval. */
private fun newPlanExercise(exercise: Exercise): TemplateExercise {
    val cardio = exercise.kind == ExerciseKind.Cardio
    val hold = !cardio && exercise.measure == ExerciseMeasure.Time
    val set =
        TemplateSet(
            id = "",
            setNumber = 1,
            reps = if (cardio || hold) 1 else DEFAULT_REPS,
            weightKg = null,
            restSeconds = if (cardio) 0 else DEFAULT_REST,
            durationS =
                when {
                    cardio -> CARDIO_SECONDS
                    hold -> HOLD_SECONDS
                    else -> null
                },
            distanceM = null,
            level = null,
            warmup = false,
        )
    return TemplateExercise(
        id = "",
        exerciseId = exercise.id,
        exerciseName = exercise.name,
        exerciseNameDe = exercise.nameDe,
        exerciseDisplayName = exercise.displayName,
        exerciseMeasure = exercise.measure,
        position = 0,
        notes = null,
        superset = null,
        warmupSets = emptyList(),
        sets = List(if (cardio) 1 else DEFAULT_SETS) { set }.numbered(),
    )
}

private const val DEFAULT_SETS = 3
private const val DEFAULT_REPS = 8
private const val DEFAULT_REST = 120
private const val HOLD_SECONDS = 30
private const val CARDIO_SECONDS = 300

private fun List<TemplateSet>.numbered(): List<TemplateSet> = mapIndexed { i, set -> set.copy(setNumber = i + 1) }

/** A superset number on a single exercise is no superset; the server wants 2 to 4 adjacent members. */
private fun List<TemplateExercise>.withoutLoneSupersets(): List<TemplateExercise> {
    val numbers = map { it.superset }
    return mapIndexed { i, exercise ->
        if (exercise.superset != null && supersetRun(numbers, i).size < 2) exercise.copy(superset = null) else exercise
    }
}

private fun List<TemplateExercise>.positioned(): List<TemplateExercise> = mapIndexed { i, e -> e.copy(position = i) }
