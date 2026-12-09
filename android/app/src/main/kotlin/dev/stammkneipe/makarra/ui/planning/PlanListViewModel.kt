package dev.stammkneipe.makarra.ui.planning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.CalendarRules
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Template
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

/** The days the list asks for: Berlin today and the six after it (the server plans routines that far). */
private const val DAYS_AHEAD = 6

/**
 * The plan list: [plans] from [today] through six days, and the user's [templates]. [failure] is a failed
 * skip, delete, or pause, shown once; the lists stay as they were.
 */
data class PlanListState(
    val today: CalendarDate? = null,
    val plans: Load<List<Plan>> = Load.Loading,
    val templates: Load<List<Template>> = Load.Loading,
    val failure: ApiFailure? = null,
)

/** What the plan list can do, so the screen takes no ViewModel. */
interface PlanListActions {
    fun start(plan: Plan)

    fun skip(plan: Plan)

    fun delete(plan: Plan)

    fun newTemplate()

    fun editTemplate(template: Template)

    fun pause(
        template: Template,
        paused: Boolean,
    )

    fun dismissFailure()
}

/**
 * Plans and templates (issue #160). Every read replaces the lists with the server's, so a replayed create
 * never shows twice. Routine plans come from the server; this never writes a plan for a routine day.
 */
class PlanListViewModel(
    private val api: MakarraApi,
    private val clock: () -> Instant,
    private val onUnauthorized: suspend () -> Unit = {},
    private val calendar: CalendarRules = DefaultCalendarRules,
) : ViewModel() {
    private val mutableState = MutableStateFlow(PlanListState())
    val state: StateFlow<PlanListState> = mutableState.asStateFlow()

    suspend fun load() {
        val today = calendar.berlinToday(clock())
        val plans = signedIn(onUnauthorized) { api.plans(today, calendar.addDays(today, DAYS_AHEAD)) }
        val templates = signedIn(onUnauthorized) { api.templates() }
        mutableState.update {
            it.copy(
                today = today,
                plans = plans.toLoad { list -> list.sortedBy { plan -> plan.plannedOn.iso } },
                templates = templates.toLoad(),
            )
        }
    }

    /** Patches the plan to `skipped`; the row shows the server's answer. */
    fun skip(planId: String) =
        write({ api.updatePlanStatus(planId, PlanStatus.Skipped, null) }) { state, plan ->
            state.copy(plans = state.plans.map { list -> list.map { if (it.id == plan.id) plan else it } })
        }

    fun delete(planId: String) =
        write({ api.deletePlan(planId) }) { state, _ ->
            state.copy(plans = state.plans.map { list -> list.filterNot { it.id == planId } })
        }

    /** Pause or resume a routine through `updateTemplate`; the server stops planning new days while paused. */
    fun setPaused(
        template: Template,
        paused: Boolean,
    ) = write({ api.updateTemplate(template.id, template.toWrite().copy(paused = paused)) }) { state, saved ->
        state.copy(templates = state.templates.map { list -> list.map { if (it.id == saved.id) saved else it } })
    }

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    private fun <T> write(
        call: suspend () -> T,
        apply: (PlanListState, T) -> PlanListState,
    ) {
        viewModelScope.launch {
            when (val result = signedIn(onUnauthorized, call)) {
                is Call.Ok -> mutableState.update { apply(it, result.value).copy(failure = null) }
                is Call.Err -> mutableState.update { it.copy(failure = result.failure) }
            }
        }
    }
}

private fun <T> Call<T>.toLoad(shape: (T) -> T = { it }): Load<T> =
    when (this) {
        is Call.Ok -> Load.Ready(shape(value))
        is Call.Err -> Load.Failed(failure)
    }

private fun <T> Load<T>.map(change: (T) -> T): Load<T> =
    when (this) {
        is Load.Ready -> Load.Ready(change(value))
        else -> this
    }
