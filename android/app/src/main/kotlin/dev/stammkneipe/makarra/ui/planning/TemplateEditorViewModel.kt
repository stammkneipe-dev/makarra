package dev.stammkneipe.makarra.ui.planning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.DEFAULT_REST_SECONDS
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseBlocks
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.MakarraApi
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the editor stands. [Failed] keeps the form open with the server's message (a 409 `exercise_kind`). */
sealed interface TemplateStatus {
    data object Editing : TemplateStatus

    data object Saving : TemplateStatus

    data class Failed(
        val failure: ApiFailure,
    ) : TemplateStatus

    data class Saved(
        val template: Template,
    ) : TemplateStatus
}

/**
 * The form of one template. [editingId] is null for a new one. [requestId] is made once per new template, so
 * a retry after a lost answer sends the same `client_request_id` and the server replays instead of creating;
 * an existing template keeps the id it was created with and the PATCH sends none. Empty [weekdays] is a
 * template, not a routine.
 */
data class TemplateEditorState(
    val editingId: String?,
    val requestId: String,
    val title: String,
    val notes: String,
    val weekdays: Set<Weekday>,
    val weights: TemplateWeights,
    val paused: Boolean,
    val exercises: List<TemplateExercise>,
    val status: TemplateStatus,
) {
    val write: TemplateWrite?
        get() {
            val trimmed = title.trim()
            if (trimmed.isEmpty() || trimmed.length > TITLE_MAX || exercises.isEmpty()) return null
            if (!weekdays.all(Weekdays::isValid)) return null
            return TemplateWrite(
                clientRequestId = requestId,
                title = trimmed,
                notes = notes.trim().ifEmpty { null },
                weekdays = weekdays.sorted(),
                weights = weights,
                paused = paused,
                exercises = exercises,
            )
        }

    val canSave: Boolean
        get() = write != null && status != TemplateStatus.Saving

    companion object {
        /** `title` max length of `TemplateCreate` in openapi.json. */
        const val TITLE_MAX = 120

        fun create(requestId: String = appRequestId()): TemplateEditorState =
            TemplateEditorState(
                editingId = null,
                requestId = requestId,
                title = "",
                notes = "",
                weekdays = emptySet(),
                weights = TemplateWeights.Progressive,
                paused = false,
                exercises = emptyList(),
                status = TemplateStatus.Editing,
            )

        fun edit(template: Template): TemplateEditorState =
            TemplateEditorState(
                editingId = template.id,
                requestId = template.clientRequestId ?: template.id,
                title = template.title,
                notes = template.notes.orEmpty(),
                weekdays = template.weekdays.filter(Weekdays::isValid).toSet(),
                weights = template.weights,
                paused = template.paused,
                exercises = template.exercises,
                status = TemplateStatus.Editing,
            )
    }
}

/** The fields of [this] as a write, for a PATCH that changes one of them. The PATCH sends no request id. */
fun Template.toWrite(): TemplateWrite =
    TemplateWrite(
        clientRequestId = clientRequestId ?: id,
        title = title,
        notes = notes,
        weekdays = weekdays,
        weights = weights,
        paused = paused,
        exercises = exercises,
    )

/** Default sets of a newly added exercise; the server fills `rest_seconds` the same way. */
private const val DEFAULT_SETS = 3
private const val DEFAULT_REPS = 10
private const val DEFAULT_HOLD_SECONDS = 60

/** Weight steps of the editor, like the live workout. */
private const val WEIGHT_STEP_KG = 1.0
private const val REPS_MAX = 100
private const val SETS_MAX = 20

/** `warmup_sets` max length in openapi.json, and the server's superset cap (ADR-012). */
private const val WARMUPS_MAX = 10
private const val SUPERSET_MAX_RUN = 4
private const val SUPERSET_NUMBERS_MAX = 15

/** A set that counts seconds: a hold (measure `time`) or a cardio interval. Reps sets have no duration. */
val TemplateExercise.timed: Boolean
    get() = sets.any { it.durationS != null }

/** Warm-ups are a strength-reps thing: the server refuses them on cardio and timed sets. */
val TemplateExercise.canWarmup: Boolean
    get() = exerciseMeasure == ExerciseMeasure.Reps && !timed && sets.none { it.durationS != null }

/** The superset run containing [index]: adjacent entries with its number, or just itself without one. */
internal fun supersetRun(
    numbers: List<Int?>,
    index: Int,
): List<Int> {
    val number = numbers[index] ?: return listOf(index)
    var low = index
    while (low > 0 && numbers[low - 1] == number) low -= 1
    var high = index
    while (high + 1 < numbers.size && numbers[high + 1] == number) high += 1
    return (low..high).toList()
}

/**
 * The merged superset numbers of [index] and the next exercise, or null when the link is refused: no next
 * exercise, already one superset, a timed exercise on either side, or a run over the server's cap.
 */
internal fun linkedNumbers(
    exercises: List<TemplateExercise>,
    index: Int,
): List<Int?>? {
    val next = index + 1
    val pair = exercises.getOrNull(index)?.let { first -> exercises.getOrNull(next)?.let { first to it } }
    val current = exercises.map { it.superset }
    val merged =
        if (pair == null) emptyList() else supersetRun(current, index) + supersetRun(current, next)
    val blockedSide = pair == null || pair.first.cannotSuperset() || pair.second.cannotSuperset()
    val alreadyJoined = pair != null && current[index] != null && current[next] == current[index]
    val refused = blockedSide || alreadyJoined || merged.size > SUPERSET_MAX_RUN
    val fresh = (1..SUPERSET_NUMBERS_MAX).firstOrNull { it !in current }
    return if (refused) {
        null
    } else {
        listOf(current[index], current[next], fresh)
            .asSequence()
            .filterNotNull()
            .map { candidate -> current.mapIndexed { i, old -> if (i in merged) candidate else old } }
            .firstOrNull { supersetRun(it, index) == merged }
    }
}

/** A timed exercise never joins a superset. */
internal fun TemplateExercise.cannotSuperset(): Boolean = timed || exerciseMeasure == ExerciseMeasure.Time

private fun List<TemplateExercise>.withSupersets(numbers: List<Int?>): List<TemplateExercise> =
    mapIndexed { i, exercise -> exercise.copy(superset = numbers[i]) }

private fun TemplateExercise.withSet(
    warmup: Boolean,
    setIndex: Int,
    change: (TemplateSet) -> TemplateSet,
): TemplateExercise =
    if (warmup) {
        copy(warmupSets = warmupSets.mapIndexed { i, set -> if (i == setIndex) change(set) else set })
    } else {
        copy(sets = sets.mapIndexed { i, set -> if (i == setIndex) change(set) else set })
    }

/**
 * Creates (`POST`, one request id per template) or updates (`PATCH`, no new request id) a template. A
 * replayed create is a success like any other: the list reads the server's rows, so it shows one template.
 */
@Suppress("TooManyFunctions") // One editor action per control of the form, like MirrorRepository's surface.
class TemplateEditorViewModel(
    initial: TemplateEditorState,
    private val api: MakarraApi,
    private val onUnauthorized: suspend () -> Unit = {},
) : ViewModel() {
    private val mutableState = MutableStateFlow(initial)
    val state: StateFlow<TemplateEditorState> = mutableState.asStateFlow()

    fun edit(change: (TemplateEditorState) -> TemplateEditorState) =
        mutableState.update { current -> change(current).copy(status = TemplateStatus.Editing) }

    fun toggleWeekday(day: Int) = edit { it.copy(weekdays = Weekdays.toggle(it.weekdays, day)) }

    /** A bike exercise is a session, not a template exercise; the picker leaves it out, and so does this. */
    fun addExercise(exercise: Exercise) {
        if (exercise.kind == ExerciseKind.Bike) return
        edit { it.copy(exercises = it.exercises + newExercise(exercise, it.exercises.size)) }
    }

    fun removeExercise(index: Int) =
        edit { state -> state.copy(exercises = state.exercises.filterIndexed { i, _ -> i != index }.renumbered()) }

    fun changeSets(
        index: Int,
        delta: Int,
    ) = changeExercise(index) { exercise ->
        val count = (exercise.sets.size + delta).coerceIn(1, SETS_MAX)
        val template = exercise.sets.last()
        val sets = List(count) { i -> exercise.sets.getOrNull(i) ?: template }
        exercise.copy(sets = sets.numbered())
    }

    /** Reps of a reps set, seconds of a timed one; applied to every work set of the exercise. */
    fun changeTarget(
        index: Int,
        delta: Int,
    ) = changeExercise(index) { exercise ->
        val sets =
            exercise.sets.map { set ->
                val duration = set.durationS
                if (duration != null) {
                    set.copy(durationS = (duration + delta * HOLD_STEP_SECONDS).coerceAtLeast(HOLD_STEP_SECONDS))
                } else {
                    set.copy(reps = (set.reps + delta).coerceIn(1, REPS_MAX))
                }
            }
        exercise.copy(sets = sets)
    }

    /** One weight step per tap on every work set; below the first step is bodyweight (no weight). */
    fun changeWeight(
        index: Int,
        delta: Int,
    ) = changeExercise(index) { exercise ->
        val sets =
            exercise.sets.map { set ->
                val next = (set.weightKg ?: 0.0) + delta * WEIGHT_STEP_KG
                set.copy(weightKg = next.takeIf { it > 0.0 })
            }
        exercise.copy(sets = sets)
    }

    /** Reps (or seconds of a timed set) of one set; [warmup] picks the warm-up list. Other sets stay. */
    fun changeSetTarget(
        index: Int,
        setIndex: Int,
        delta: Int,
        warmup: Boolean = false,
    ) = changeExercise(index) { exercise ->
        exercise.withSet(warmup, setIndex) { set ->
            val duration = set.durationS
            if (duration != null) {
                set.copy(durationS = (duration + delta * HOLD_STEP_SECONDS).coerceAtLeast(HOLD_STEP_SECONDS))
            } else {
                set.copy(reps = (set.reps + delta).coerceIn(1, REPS_MAX))
            }
        }
    }

    /** One weight step on one set; below the first step is bodyweight (no weight). */
    fun changeSetWeight(
        index: Int,
        setIndex: Int,
        delta: Int,
        warmup: Boolean = false,
    ) = changeExercise(index) { exercise ->
        exercise.withSet(warmup, setIndex) { set ->
            val next = (set.weightKg ?: 0.0) + delta * WEIGHT_STEP_KG
            set.copy(weightKg = next.takeIf { it > 0.0 })
        }
    }

    /** Appends a copy of the last set of the chosen list; work sets stay within [SETS_MAX], warm-ups within 10. */
    fun addSet(
        index: Int,
        warmup: Boolean = false,
    ) = changeExercise(index) { exercise ->
        val source =
            if (warmup) exercise.warmupSets.lastOrNull() ?: exercise.sets.firstOrNull() else exercise.sets.lastOrNull()
        val list = if (warmup) exercise.warmupSets else exercise.sets
        val cap = if (warmup) WARMUPS_MAX else SETS_MAX
        val warmupRefused = warmup && !exercise.canWarmup
        if (source == null || list.size >= cap || warmupRefused) {
            exercise
        } else {
            val added = source.copy(id = "", warmup = warmup)
            if (warmup) {
                exercise.copy(warmupSets = (exercise.warmupSets + added).numbered())
            } else {
                exercise.copy(sets = (exercise.sets + added).numbered())
            }
        }
    }

    /** Removes one set; a work-set list keeps at least one, warm-ups may all go. */
    fun removeSet(
        index: Int,
        setIndex: Int,
        warmup: Boolean = false,
    ) = changeExercise(index) { exercise ->
        if (warmup) {
            exercise.copy(warmupSets = exercise.warmupSets.filterIndexed { i, _ -> i != setIndex }.numbered())
        } else if (exercise.sets.size > 1) {
            exercise.copy(sets = exercise.sets.filterIndexed { i, _ -> i != setIndex }.numbered())
        } else {
            exercise
        }
    }

    /** Rest of the work sets of exercise [index] in 15 s steps, 0…900 s (iOS `PlanItem+Rest`); warm-ups keep theirs. */
    fun changeRest(
        index: Int,
        delta: Int,
    ) = changeExercise(index) { exercise ->
        val current = exercise.sets.firstOrNull()?.restSeconds ?: DEFAULT_REST_SECONDS
        val rest = (current + delta * REST_STEP_SECONDS).coerceIn(REST_MIN_SECONDS, REST_MAX_SECONDS)
        exercise.copy(sets = exercise.sets.map { it.copy(restSeconds = rest) })
    }

    /** "An den Anfang", "Nach oben", "Nach unten" (iOS `PlanEditor` context menu); a superset moves as one block. */
    fun move(
        index: Int,
        move: ExerciseMove,
    ) = edit { state ->
        val reordering = ExerciseBlocks.moved(state.exercises.flowEntries(), index, move) ?: return@edit state
        val moved =
            reordering.order.mapIndexed { position, from ->
                state.exercises[from].copy(superset = reordering.supersets[position])
            }
        state.copy(exercises = moved.renumbered())
    }

    /** Links exercises [index] and the next one into one superset (same number); a refused link changes nothing. */
    fun linkWithNext(index: Int) =
        edit { state ->
            val numbers = linkedNumbers(state.exercises, index) ?: return@edit state
            state.copy(exercises = state.exercises.withSupersets(numbers))
        }

    /** Clears the superset number of the run containing [index]. */
    fun unlink(index: Int) =
        edit { state ->
            val exercises = state.exercises
            if (index !in exercises.indices) return@edit state
            val run = supersetRun(exercises.map { it.superset }, index)
            state.copy(
                exercises =
                    exercises.withSupersets(
                        exercises.mapIndexed { i, exercise -> if (i in run) null else exercise.superset },
                    ),
            )
        }

    fun save() {
        val current = mutableState.value
        val write = current.write ?: return
        if (!current.canSave) return
        mutableState.update { it.copy(status = TemplateStatus.Saving) }
        viewModelScope.launch {
            val id = current.editingId
            val saved =
                signedIn(onUnauthorized) {
                    if (id == null) api.createTemplate(write).value else api.updateTemplate(id, write)
                }
            val status =
                when (saved) {
                    is Call.Ok -> TemplateStatus.Saved(saved.value)
                    is Call.Err -> TemplateStatus.Failed(saved.failure)
                }
            mutableState.update { it.copy(status = status) }
        }
    }

    private fun changeExercise(
        index: Int,
        change: (TemplateExercise) -> TemplateExercise,
    ) = edit { state ->
        state.copy(exercises = state.exercises.mapIndexed { i, item -> if (i == index) change(item) else item })
    }

    private companion object {
        const val HOLD_STEP_SECONDS = 5
    }
}

private fun newExercise(
    exercise: Exercise,
    position: Int,
): TemplateExercise {
    val timed = exercise.kind == ExerciseKind.Cardio || exercise.measure == ExerciseMeasure.Time
    val set =
        TemplateSet(
            id = "",
            setNumber = 1,
            reps = if (timed) 1 else DEFAULT_REPS,
            weightKg = null,
            restSeconds = DEFAULT_REST_SECONDS,
            durationS = if (timed) DEFAULT_HOLD_SECONDS else null,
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
        position = position,
        notes = null,
        superset = null,
        warmupSets = emptyList(),
        sets = List(DEFAULT_SETS) { set }.numbered(),
    )
}

private fun List<TemplateSet>.numbered(): List<TemplateSet> = mapIndexed { i, set -> set.copy(setNumber = i + 1) }

private fun List<TemplateExercise>.renumbered(): List<TemplateExercise> = mapIndexed { i, e -> e.copy(position = i) }

/** What the template form can do; [onAddExercise] opens the picker. The screen takes no ViewModel. */
@Suppress("TooManyFunctions") // One action per control of the form, mirroring the ViewModel.
class TemplateEditorActions(
    private val model: TemplateEditorViewModel,
    private val onAddExercise: () -> Unit,
) {
    fun change(step: (TemplateEditorState) -> TemplateEditorState) = model.edit(step)

    fun toggleDay(day: Int) = model.toggleWeekday(day)

    fun addExercise() = onAddExercise()

    fun remove(index: Int) = model.removeExercise(index)

    fun sets(
        index: Int,
        delta: Int,
    ) = model.changeSets(index, delta)

    fun target(
        index: Int,
        delta: Int,
    ) = model.changeTarget(index, delta)

    fun weight(
        index: Int,
        delta: Int,
    ) = model.changeWeight(index, delta)

    fun setTarget(
        index: Int,
        setIndex: Int,
        delta: Int,
        warmup: Boolean = false,
    ) = model.changeSetTarget(index, setIndex, delta, warmup)

    fun setWeight(
        index: Int,
        setIndex: Int,
        delta: Int,
        warmup: Boolean = false,
    ) = model.changeSetWeight(index, setIndex, delta, warmup)

    fun addSet(
        index: Int,
        warmup: Boolean = false,
    ) = model.addSet(index, warmup)

    fun removeSet(
        index: Int,
        setIndex: Int,
        warmup: Boolean = false,
    ) = model.removeSet(index, setIndex, warmup)

    fun rest(
        index: Int,
        delta: Int,
    ) = model.changeRest(index, delta)

    fun move(
        index: Int,
        move: ExerciseMove,
    ) = model.move(index, move)

    fun linkNext(index: Int) = model.linkWithNext(index)

    fun unlink(index: Int) = model.unlink(index)

    fun save() = model.save()
}
