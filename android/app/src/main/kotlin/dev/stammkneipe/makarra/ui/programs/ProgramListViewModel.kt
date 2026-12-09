package dev.stammkneipe.makarra.ui.programs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.signedIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The program list. [run] is the active run, or null when there is none: that is the list alone, not an
 * error. A failed run read leaves the card out and keeps the list. [failure] is a failed "today's workout".
 */
data class ProgramListState(
    val programs: Load<List<Program>> = Load.Loading,
    val run: ProgramRun? = null,
    val fetchingPlan: Boolean = false,
    val failure: ApiFailure? = null,
)

/** Lists programs and the current run; "Heutiges Training" asks the server for the run's next plan. */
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
                        is Call.Err -> null
                    },
            )
        }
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

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }
}
