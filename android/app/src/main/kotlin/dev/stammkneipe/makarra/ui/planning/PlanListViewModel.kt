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
 * The count a plan card shows. `GET /api/plans` embeds the exercises, so the count is theirs; a plan
 * whose exercises did not decode shows no count rather than a misleading "Exercises: 0".
 */
internal fun Plan.exerciseCountOrNull(): Int? = exercises.size.takeIf { it > 0 }

/**
 * The plan list: [plans] from [today] through six days, and the user's [templates]. [offline] means both
 * lists are the last mirror because the server did not answer. [failure] is a failed skip, delete, or pause,
 * shown once; the lists stay as they were.
 */
data class PlanListState(
    val today: CalendarDate? = null,
    val plans: Load<List<Plan>> = Load.Loading,
    val templates: Load<List<Template>> = Load.Loading,
    val offline: Boolean = false,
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
 * Plans and templates (issues #160, #217). The lists are the mirror: shown first, then refreshed from the
 * server, so a replayed create never shows twice. Offline the last mirror stays with a hint, not an error.
 * Routine plans come from the server; this never writes a plan for a routine day.
 */
class PlanListViewModel(
    private val api: MakarraApi,
    private val mirror: PlanningMirror,
    private val clock: () -> Instant,
    private val onUnauthorized: suspend () -> Unit = {},
    private val calendar: CalendarRules = DefaultCalendarRules,
) : ViewModel() {
    private val mutableState = MutableStateFlow(PlanListState())
    val state: StateFlow<PlanListState> = mutableState.asStateFlow()

    suspend fun load() {
        val today = calendar.berlinToday(clock())
        val last = calendar.addDays(today, DAYS_AHEAD)
        showMirror(today, last)
        val plans = signedIn(onUnauthorized) { mirror.refreshPlans(today, last) }
        val templates = signedIn(onUnauthorized) { mirror.refreshTemplates() }
        val shownPlans = plans.orMirror { mirroredPlans(today, last) }
        val shownTemplates = templates.orMirror { mirror.templates() }
        mutableState.update {
            it.copy(
                today = today,
                plans = shownPlans,
                templates = shownTemplates,
                offline = plans.offline || templates.offline,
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

    /** The mirror before the server answers; an empty mirror keeps the spinner, it may be a first start. */
    private suspend fun showMirror(
        today: CalendarDate,
        last: CalendarDate,
    ) {
        val plans = mirroredPlans(today, last)
        val templates = mirror.templates()
        mutableState.update {
            it.copy(
                today = today,
                plans = if (plans.isEmpty()) it.plans else Load.Ready(plans),
                templates = if (templates.isEmpty()) it.templates else Load.Ready(templates),
            )
        }
    }

    /** The mirror may be from an earlier day: only [today] through [last], oldest first. */
    private suspend fun mirroredPlans(
        today: CalendarDate,
        last: CalendarDate,
    ): List<Plan> = mirror.plans().filter { it.plannedOn.iso in today.iso..last.iso }.sortedBy { it.plannedOn.iso }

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

/** The mirror after a refresh, and offline; any other failure is shown. */
private suspend fun <T> Call<Unit>.orMirror(read: suspend () -> T): Load<T> =
    when (this) {
        is Call.Ok -> Load.Ready(read())
        is Call.Err -> if (failure.isOffline) Load.Ready(read()) else Load.Failed(failure)
    }

private val Call<Unit>.offline: Boolean
    get() = this is Call.Err && failure.isOffline

private fun <T> Load<T>.map(change: (T) -> T): Load<T> =
    when (this) {
        is Load.Ready -> Load.Ready(change(value))
        else -> this
    }
