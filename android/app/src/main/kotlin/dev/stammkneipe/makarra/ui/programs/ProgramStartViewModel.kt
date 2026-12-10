package dev.stammkneipe.makarra.ui.programs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.NewProgramRun
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.StartWeight
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.Weekday
import dev.stammkneipe.makarra.model.appRequestId
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.PlanningMirror
import dev.stammkneipe.makarra.ui.planning.Weekdays
import dev.stammkneipe.makarra.ui.planning.signedIn
import dev.stammkneipe.makarra.ui.planning.toWrite
import dev.stammkneipe.makarra.ui.tracking.decimal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What one start attempt led to (issue #161). Only [NeedsReplace] opens the confirm dialog. */
sealed interface StartOutcome {
    /** [unpaused] are overlapping routines the user wanted paused whose PATCH failed; they still plan. */
    data class Started(
        val run: ProgramRun,
        val unpaused: List<Template> = emptyList(),
    ) : StartOutcome

    data class NeedsReplace(
        val activeRunId: String,
    ) : StartOutcome

    data class Failed(
        val failure: ApiFailure,
    ) : StartOutcome
}

/** The start flow as the screen shows it: nothing sent yet, a call in flight, or the last [StartOutcome]. */
sealed interface StartState {
    data object Idle : StartState

    data object Sending : StartState

    data class Done(
        val outcome: StartOutcome,
    ) : StartState
}

/** One start weight row: a main exercise of the program and what was typed. Blank lets the server choose. */
data class WeightField(
    val exerciseId: String,
    val name: String,
    val text: String = "",
) {
    /** Blank is [StartWeightInput.Blank]; typed text outside 0…500 kg or unreadable is [StartWeightInput.Bad]. */
    val input: StartWeightInput
        get() {
            if (text.isBlank()) return StartWeightInput.Blank
            val kg = decimal(text)
            return if (kg != null && kg in 0.0..MAX_START_KG) StartWeightInput.Kg(kg) else StartWeightInput.Bad
        }
}

sealed interface StartWeightInput {
    data object Blank : StartWeightInput

    data object Bad : StartWeightInput

    data class Kg(
        val value: Double,
    ) : StartWeightInput
}

/** `weight_kg` maximum of `ProgramRunCreate.start_weights` in openapi.json. */
internal const val MAX_START_KG = 500.0

/** An active routine that also plans on [days] of the chosen start days. */
data class RoutineOverlap(
    val routine: Template,
    val days: List<Weekday>,
)

/**
 * The start form the user fills in: chips 1…7 (at least one, no default), growing weights, a start weight
 * per main exercise, and whether overlapping routines are paused after the start (off by default, like iOS).
 */
data class StartForm(
    val weekdays: Set<Weekday> = emptySet(),
    val progressive: Boolean = true,
    val weights: List<WeightField> = emptyList(),
    val pausesRoutines: Boolean = false,
) {
    val canStart: Boolean
        get() = weekdays.isNotEmpty() && weights.none { it.input == StartWeightInput.Bad }

    val startWeights: List<StartWeight>
        get() =
            weights.mapNotNull { field ->
                when (val input = field.input) {
                    is StartWeightInput.Kg -> StartWeight(field.exerciseId, input.value)
                    StartWeightInput.Blank, StartWeightInput.Bad -> null
                }
            }

    /** [text] typed into the weight row of [exerciseId]; other rows stay. */
    fun withWeight(
        exerciseId: String,
        text: String,
    ): StartForm = copy(weights = weights.map { if (it.exerciseId == exerciseId) it.copy(text = text) else it })

    /** Active routines (weekdays, not paused) that plan on one of the chosen days. */
    fun overlapping(routines: List<Template>): List<RoutineOverlap> =
        routines.mapNotNull { routine ->
            val shared = weekdays.intersect(routine.weekdays.toSet()).sorted()
            val active = routine.weekdays.isNotEmpty() && !routine.paused
            if (active && shared.isNotEmpty()) RoutineOverlap(routine, shared) else null
        }
}

/** The main exercises of [program] that take a weight, once each, in workout order (iOS `mainExercises`). */
fun startWeightFields(program: Program): List<WeightField> =
    program.workouts
        .flatMap { it.exercises }
        .filter { it.main && it.durationS == null }
        .distinctBy { it.exerciseId }
        .map { WeightField(it.exerciseId, it.exerciseDisplayName) }

/** Pauses each of [routines] through `updateTemplate`; returns those whose PATCH failed. */
private suspend fun pauseAll(
    routines: List<Template>,
    api: MakarraApi,
    onUnauthorized: suspend () -> Unit,
): List<Template> =
    routines.filter { routine ->
        val write = routine.toWrite().copy(paused = true)
        signedIn(onUnauthorized) { api.updateTemplate(routine.id, write) } is Call.Err
    }

/** The choices the user made; kept so the confirm sends the same run with `replace: true`. */
private data class StartChoice(
    val programId: String,
    val weekdays: List<Weekday>,
    val progressive: Boolean,
    val startWeights: List<StartWeight>,
    val pauses: List<Template>,
)

/**
 * Starts a program run. The first call sends `replace: false` with a new `client_request_id`. A 409
 * `active_run` is [StartOutcome.NeedsReplace] and nothing else is sent until [confirmReplace]; the confirm
 * sends `replace: true` with the same id, because the 409 created nothing. Any other failure keeps the id too,
 * so a retry after a lost answer is a replay, not a second run. Only a started run makes the next start new.
 * After a start, the overlapping routines the user chose to pause are paused through `updateTemplate`.
 */
class ProgramStartViewModel(
    private val api: MakarraApi,
    private val mirror: PlanningMirror,
    private val onUnauthorized: suspend () -> Unit = {},
) : ViewModel() {
    private val mutableState = MutableStateFlow<StartState>(StartState.Idle)
    val state: StateFlow<StartState> = mutableState.asStateFlow()

    private val mutableForm = MutableStateFlow(StartForm())
    val form: StateFlow<StartForm> = mutableForm.asStateFlow()

    private val mutableRoutines = MutableStateFlow(emptyList<Template>())

    /** The user's templates; [StartForm.overlapping] picks the routines among them. */
    val routines: StateFlow<List<Template>> = mutableRoutines.asStateFlow()

    private var requestId: String? = null
    private var choice: StartChoice? = null

    /** One POST. Weekdays outside 1…7 or none at all are not sent: the server stores what the chips say. */
    suspend fun start(
        programId: String,
        weekdays: List<Int>,
        progressive: Boolean,
        replace: Boolean,
        startWeights: List<StartWeight> = emptyList(),
    ): StartOutcome {
        require(weekdays.isNotEmpty() && weekdays.all(Weekdays::isValid)) { "weekdays must be 1…7, at least one" }
        val id = requestId ?: appRequestId().also { requestId = it }
        val body = NewProgramRun(id, programId, weekdays.distinct().sorted(), progressive, replace, startWeights)
        return try {
            val run = api.startProgramRun(body).value
            requestId = null
            StartOutcome.Started(run)
        } catch (unauthorized: ApiFailure.Unauthorized) {
            onUnauthorized()
            StartOutcome.Failed(unauthorized)
        } catch (conflict: ApiFailure.Conflict) {
            val details = conflict.body.details
            val active = details?.id
            if (!replace && details?.reason == ACTIVE_RUN && active != null) {
                StartOutcome.NeedsReplace(active)
            } else {
                StartOutcome.Failed(conflict)
            }
        } catch (failed: ApiFailure) {
            StartOutcome.Failed(failed)
        }
    }

    /** The weight rows of [program], once; a reload of the same program keeps what was typed. */
    fun prepare(program: Program) {
        val fields = startWeightFields(program)
        mutableForm.update { if (it.weights.isEmpty()) it.copy(weights = fields) else it }
    }

    /** The templates for the overlap hint: refreshed when the server answers, else the last mirror. */
    suspend fun loadRoutines() {
        signedIn(onUnauthorized) { mirror.refreshTemplates() }
        mutableRoutines.value = mirror.templates()
    }

    fun toggleDay(day: Int) = mutableForm.update { it.copy(weekdays = Weekdays.toggle(it.weekdays, day)) }

    fun setProgressive(on: Boolean) = mutableForm.update { it.copy(progressive = on) }

    /** A start weight or the pause switch; see [StartForm.withWeight]. */
    fun edit(change: (StartForm) -> StartForm) = mutableForm.update(change)

    /** "Plan starten" with the form: never `replace: true`. */
    fun begin(programId: String) {
        val current = mutableForm.value
        if (!current.canStart) return
        val pauses = if (current.pausesRoutines) current.overlapping(routines.value).map { it.routine } else emptyList()
        val next = StartChoice(programId, current.weekdays.sorted(), current.progressive, current.startWeights, pauses)
        send(next, replace = false)
    }

    /** The confirm button of the dialog; does nothing unless the last answer was [StartOutcome.NeedsReplace]. */
    fun confirmReplace() {
        val current = mutableState.value
        val last = choice
        if (current !is StartState.Done || current.outcome !is StartOutcome.NeedsReplace || last == null) return
        send(last, replace = true)
    }

    /** Closes the dialog or the error without sending anything. */
    fun dismiss() {
        if (mutableState.value is StartState.Done) mutableState.value = StartState.Idle
    }

    private fun send(
        next: StartChoice,
        replace: Boolean,
    ) {
        if (mutableState.value == StartState.Sending) return
        if (next.weekdays.isEmpty() || !next.weekdays.all(Weekdays::isValid)) return
        choice = next
        mutableState.value = StartState.Sending
        viewModelScope.launch {
            val outcome = start(next.programId, next.weekdays, next.progressive, replace, next.startWeights)
            // Routines pause only after the run started, so a failed start leaves them as they were.
            val shown =
                if (outcome is StartOutcome.Started && next.pauses.isNotEmpty()) {
                    outcome.copy(unpaused = pauseAll(next.pauses, api, onUnauthorized)).also { loadRoutines() }
                } else {
                    outcome
                }
            mutableState.value = StartState.Done(shown)
        }
    }

    private companion object {
        const val ACTIVE_RUN = "active_run"
    }
}
