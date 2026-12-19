package dev.stammkneipe.makarra.ui.programs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ProgramRunPatch
import dev.stammkneipe.makarra.model.appRequestId
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.signedIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

/** What the Kraft tab's "Trainingsplan" section can do; the overview wires it to [ProgramListViewModel]. */
interface ProgramSectionActions {
    fun choose()

    fun startNext()

    fun update(patch: ProgramRunPatch)

    fun openProgram(id: String)

    fun repeat()

    fun editRepeat(change: (RepeatForm) -> RepeatForm)

    fun sendRepeat()

    fun confirmRepeatReplace()

    fun closeRepeat()

    fun dismissFailure()
}

/** What the program list can do, so the screen takes no ViewModel. */
interface ProgramListActions {
    fun open(program: Program)

    fun delete(program: Program)

    fun compose()

    fun dismissFailure()

    fun back()
}

/** "Wiederholen" of a finished run: the open form, the send, or a 409 `active_run` that asks first. */
sealed interface RepeatState {
    data object Closed : RepeatState

    data class Editing(
        val form: RepeatForm,
        val sending: Boolean = false,
        val failure: ApiFailure? = null,
    ) : RepeatState

    /** Another run is active; only the confirm sends `replace: true`, with the same request id. */
    data class NeedsReplace(
        val form: RepeatForm,
    ) : RepeatState
}

/**
 * The program list and the Kraft tab's "Trainingsplan" section (iOS `ProgramModel`). [run] is the active
 * or finished run, or null when there is none: that is "Trainingsplan wählen", not an error. [runLoaded]
 * is false until the run was read once. [failure] is a failed write, shown once.
 */
data class ProgramListState(
    val programs: Load<List<Program>> = Load.Loading,
    val run: ProgramRun? = null,
    val runLoaded: Boolean = false,
    val fetchingPlan: Boolean = false,
    val updating: Boolean = false,
    val repeat: RepeatState = RepeatState.Closed,
    val failure: ApiFailure? = null,
) {
    val builtin: List<Program>
        get() = (programs as? Load.Ready)?.value?.filter(Program::builtin).orEmpty()

    val own: List<Program>
        get() = (programs as? Load.Ready)?.value?.filterNot(Program::builtin).orEmpty()

    fun program(id: String?): Program? {
        val list = (programs as? Load.Ready)?.value
        return id?.let { wanted -> list?.firstOrNull { it.id == wanted } }
    }
}

/**
 * Lists programs and the current run; "Training starten" asks the server for the run's next plan. The run
 * card's menu changes days, toggles growing weights, and ends the run (`PATCH /api/program-runs/{id}`); a
 * finished run is dismissed or repeated. Own programs can be deleted.
 */
@Suppress("TooManyFunctions") // One action per control of the run card, completion card, and list.
class ProgramListViewModel(
    private val api: MakarraApi,
    private val locale: () -> String,
    private val onUnauthorized: suspend () -> Unit = {},
) : ViewModel() {
    private val mutableState = MutableStateFlow(ProgramListState())
    val state: StateFlow<ProgramListState> = mutableState.asStateFlow()

    suspend fun load() {
        val programs = signedIn(onUnauthorized) { api.programs(locale()) }
        val run = signedIn(onUnauthorized) { api.currentProgramRun() }
        mutableState.update {
            it.copy(
                programs =
                    when (programs) {
                        is Call.Ok -> Load.Ready(programs.value)
                        is Call.Err -> Load.Failed(programs.failure)
                    },
                run =
                    when (run) {
                        is Call.Ok -> run.value
                        is Call.Err -> it.run
                    },
                runLoaded = it.runLoaded || run is Call.Ok,
            )
        }
    }

    /** After a finished workout: the run's progress, without the list. */
    suspend fun reloadRun() {
        val run = signedIn(onUnauthorized) { api.currentProgramRun() }
        if (run is Call.Ok) mutableState.update { it.copy(run = run.value, runLoaded = true) }
    }

    /**
     * `POST next-plan`, then [onPlan] (the live workout's `startPlan`). Without a next session the button is
     * disabled and this does nothing.
     */
    fun todaysWorkout(onPlan: (Plan) -> Unit) {
        val run = mutableState.value.run ?: return
        if (run.next == null || mutableState.value.fetchingPlan) return
        mutableState.update { it.copy(fetchingPlan = true, failure = null) }
        viewModelScope.launch {
            when (val plan = signedIn(onUnauthorized) { api.nextProgramPlan(run.id) }) {
                is Call.Ok -> {
                    mutableState.update { it.copy(fetchingPlan = false) }
                    onPlan(plan.value)
                }
                is Call.Err -> mutableState.update { it.copy(fetchingPlan = false, failure = plan.failure) }
            }
        }
    }

    /** One change of the running program, like iOS `ProgramModel.update`. End and dismiss clear the card. */
    fun update(patch: ProgramRunPatch) {
        val run = mutableState.value.run ?: return
        if (mutableState.value.updating) return
        mutableState.update { it.copy(updating = true, failure = null) }
        viewModelScope.launch {
            when (val saved = signedIn(onUnauthorized) { api.updateProgramRun(run.id, patch) }) {
                is Call.Ok ->
                    mutableState.update {
                        val shown =
                            when (patch) {
                                ProgramRunPatch.End, ProgramRunPatch.Dismiss -> null
                                is ProgramRunPatch.ChangeDays, is ProgramRunPatch.SetProgressive -> saved.value
                            }
                        it.copy(run = shown, updating = false)
                    }
                is Call.Err -> mutableState.update { it.copy(updating = false, failure = saved.failure) }
            }
        }
    }

    /** Deletes an own program; a running copy stays (the server keeps it). */
    fun delete(program: Program) {
        if (program.builtin) return
        viewModelScope.launch {
            when (val deleted = signedIn(onUnauthorized) { api.deleteProgram(program.id) }) {
                is Call.Ok ->
                    mutableState.update { state ->
                        val list = (state.programs as? Load.Ready)?.value
                        val left = list?.filterNot { it.id == program.id }
                        if (left == null) state else state.copy(programs = Load.Ready(left))
                    }
                is Call.Err -> mutableState.update { it.copy(failure = deleted.failure) }
            }
        }
    }

    /** A composed program joins the list at once, like iOS `ProgramModel.create`. */
    fun added(program: Program) =
        mutableState.update { state ->
            val list = (state.programs as? Load.Ready)?.value ?: return@update state
            state.copy(programs = Load.Ready(list.filterNot { it.id == program.id } + program))
        }

    /** Opens "Wiederholen" for the finished run with its days, weights, and a new request id. */
    fun openRepeat(locale: Locale) {
        val run = mutableState.value.run ?: return
        mutableState.update { it.copy(repeat = RepeatState.Editing(RepeatForm.of(run, appRequestId(), locale))) }
    }

    fun editRepeat(change: (RepeatForm) -> RepeatForm) =
        mutableState.update { state ->
            val repeat = state.repeat
            if (repeat is RepeatState.Editing && !repeat.sending) {
                state.copy(repeat = repeat.copy(form = change(repeat.form), failure = null))
            } else {
                state
            }
        }

    fun closeRepeat() = mutableState.update { it.copy(repeat = RepeatState.Closed) }

    /** "Plan starten" of the repeat form: never `replace: true`. */
    fun sendRepeat() {
        val repeat = mutableState.value.repeat
        if (repeat !is RepeatState.Editing || repeat.sending) return
        sendRepeat(repeat.form, replace = false)
    }

    /** The confirm of the replace dialog; nothing unless the last answer was 409 `active_run`. */
    fun confirmRepeatReplace() {
        val repeat = mutableState.value.repeat
        if (repeat is RepeatState.NeedsReplace) sendRepeat(repeat.form, replace = true)
    }

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    private fun sendRepeat(
        form: RepeatForm,
        replace: Boolean,
    ) {
        val body = form.body()?.copy(replace = replace) ?: return
        mutableState.update { it.copy(repeat = RepeatState.Editing(form, sending = true)) }
        viewModelScope.launch {
            val outcome =
                try {
                    Call.Ok(api.repeatProgramRun(body).value)
                } catch (unauthorized: ApiFailure.Unauthorized) {
                    onUnauthorized()
                    Call.Err(unauthorized)
                } catch (failed: ApiFailure) {
                    Call.Err(failed)
                }
            mutableState.update { state ->
                when (outcome) {
                    is Call.Ok -> state.copy(run = outcome.value, runLoaded = true, repeat = RepeatState.Closed)
                    is Call.Err -> {
                        val failure = outcome.failure
                        val activeRun =
                            failure is ApiFailure.Conflict && failure.body.details?.reason == ACTIVE_RUN && !replace
                        state.copy(
                            repeat =
                                if (activeRun) {
                                    RepeatState.NeedsReplace(form)
                                } else {
                                    RepeatState.Editing(form, failure = failure)
                                },
                        )
                    }
                }
            }
        }
    }

    private companion object {
        const val ACTIVE_RUN = "active_run"
    }
}
