package dev.stammkneipe.makarra.ui.programs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.NewProgramRun
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.Weekday
import dev.stammkneipe.makarra.model.appRequestId
import dev.stammkneipe.makarra.ui.planning.Weekdays
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What one start attempt led to (issue #161). Only [NeedsReplace] opens the confirm dialog. */
sealed interface StartOutcome {
    data class Started(
        val run: ProgramRun,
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

/** The start form the user fills in: chips 1…7 (at least one, no default) and growing weights. */
data class StartForm(
    val weekdays: Set<Weekday> = emptySet(),
    val progressive: Boolean = true,
) {
    val canStart: Boolean
        get() = weekdays.isNotEmpty()
}

/** The choices the user made; kept so the confirm sends the same run with `replace: true`. */
private data class StartChoice(
    val programId: String,
    val weekdays: List<Weekday>,
    val progressive: Boolean,
)

/**
 * Starts a program run. The first call sends `replace: false` with a new `client_request_id`. A 409
 * `active_run` is [StartOutcome.NeedsReplace] and nothing else is sent until [confirmReplace]; the confirm
 * sends `replace: true` with the same id, because the 409 created nothing. Any other failure keeps the id too,
 * so a retry after a lost answer is a replay, not a second run. Only a started run makes the next start new.
 */
class ProgramStartViewModel(
    private val api: MakarraApi,
    private val onUnauthorized: suspend () -> Unit = {},
) : ViewModel() {
    private val mutableState = MutableStateFlow<StartState>(StartState.Idle)
    val state: StateFlow<StartState> = mutableState.asStateFlow()

    private val mutableForm = MutableStateFlow(StartForm())
    val form: StateFlow<StartForm> = mutableForm.asStateFlow()

    private var requestId: String? = null
    private var choice: StartChoice? = null

    /** One POST. Weekdays outside 1…7 or none at all are not sent: the server stores what the chips say. */
    suspend fun start(
        programId: String,
        weekdays: List<Int>,
        progressive: Boolean,
        replace: Boolean,
    ): StartOutcome {
        require(weekdays.isNotEmpty() && weekdays.all(Weekdays::isValid)) { "weekdays must be 1…7, at least one" }
        val id = requestId ?: appRequestId().also { requestId = it }
        val body = NewProgramRun(id, programId, weekdays.distinct().sorted(), progressive, replace)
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

    fun toggleDay(day: Int) = mutableForm.update { it.copy(weekdays = Weekdays.toggle(it.weekdays, day)) }

    fun setProgressive(on: Boolean) = mutableForm.update { it.copy(progressive = on) }

    /** "Plan starten" with the form: never `replace: true`. */
    fun begin(programId: String) {
        val current = mutableForm.value
        if (!current.canStart) return
        send(StartChoice(programId, current.weekdays.sorted(), current.progressive), replace = false)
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
            val outcome = start(next.programId, next.weekdays, next.progressive, replace)
            mutableState.value = StartState.Done(outcome)
        }
    }

    private companion object {
        const val ACTIVE_RUN = "active_run"
    }
}
