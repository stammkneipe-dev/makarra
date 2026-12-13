package dev.stammkneipe.makarra.ui.planning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.data.DeletePlanPayload
import dev.stammkneipe.makarra.data.PatchPlanPayload
import dev.stammkneipe.makarra.data.PatchTemplatePayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxKind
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
    private val queue: PlanningQueue,
    private val clock: () -> Instant,
    private val onUnauthorized: suspend () -> Unit = {},
) : ViewModel() {
    private val outbox = queue.outbox
    private val mutableState = MutableStateFlow(PlanListState())
    val state: StateFlow<PlanListState> = mutableState.asStateFlow()

    suspend fun load() {
        // Queued skip, delete, and pause go first, so the server's rows below already have them.
        queue.flush()
        val today = DefaultCalendarRules.berlinToday(clock())
        val last = DefaultCalendarRules.addDays(today, DAYS_AHEAD)
        showMirror(today, last)
        val plans = signedIn(onUnauthorized) { mirror.refreshPlans(today, last) }
        val templates = signedIn(onUnauthorized) { mirror.refreshTemplates() }
        val shownPlans = plans.orMirror { mirroredPlans(today, last) }.withQueuedPlans()
        val shownTemplates = templates.orMirror { mirror.templates() }.withQueuedTemplates()
        mutableState.update {
            it.copy(
                today = today,
                plans = shownPlans,
                templates = shownTemplates,
                offline = plans.offline || templates.offline,
            )
        }
    }

    /** Patches the plan to `skipped`; offline the PATCH is queued and the card shows the new status. */
    fun skip(planId: String) =
        write(
            call = { api.updatePlanStatus(planId, PlanStatus.Skipped, null) },
            queue = {
                val payload = PatchPlanPayload(planId, PlanStatus.Skipped, null)
                outbox.queue(OutboxKind.PatchPlan, PatchPlanPayload.serializer(), payload, clock())
            },
            queued = { state ->
                state.copy(
                    plans =
                        state.plans.map { list ->
                            list.map { if (it.id == planId) it.copy(status = PlanStatus.Skipped) else it }
                        },
                )
            },
        ) { state, plan ->
            state.copy(plans = state.plans.map { list -> list.map { if (it.id == plan.id) plan else it } })
        }

    /** Deletes the plan; offline the DELETE is queued and the card leaves the list. */
    fun delete(planId: String) =
        write(
            call = { api.deletePlan(planId) },
            queue = {
                outbox.queue(OutboxKind.DeletePlan, DeletePlanPayload.serializer(), DeletePlanPayload(planId), clock())
            },
            queued = { state -> state.hidePlan(planId) },
            apply = { state, _ -> state.hidePlan(planId) },
        )

    /** Pause or resume a routine through `updateTemplate`; offline the PATCH is queued and the switch moves. */
    fun setPaused(
        template: Template,
        paused: Boolean,
    ) = write(
        call = { api.updateTemplate(template.id, template.toWrite().copy(paused = paused)) },
        queue = {
            val payload = PatchTemplatePayload.of(template.id, template.toWrite().copy(paused = paused))
            outbox.queue(OutboxKind.PatchTemplate, PatchTemplatePayload.serializer(), payload, clock())
        },
        queued = { state ->
            state.copy(
                templates =
                    state.templates.map { list ->
                        list.map { if (it.id == template.id) it.copy(paused = paused) else it }
                    },
            )
        },
    ) { state, saved ->
        state.copy(templates = state.templates.map { list -> list.map { if (it.id == saved.id) saved else it } })
    }

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    private suspend fun Load<List<Plan>>.withQueuedPlans(): Load<List<Plan>> =
        if (this is Load.Ready) Load.Ready(queuedPlans(value, outbox)) else this

    private suspend fun Load<List<Template>>.withQueuedTemplates(): Load<List<Template>> =
        if (this is Load.Ready) Load.Ready(queuedTemplates(value, outbox)) else this

    /** The mirror before the server answers; an empty mirror keeps the spinner, it may be a first start. */
    private suspend fun showMirror(
        today: CalendarDate,
        last: CalendarDate,
    ) {
        val plans = queuedPlans(mirroredPlans(today, last), outbox)
        val templates = queuedTemplates(mirror.templates(), outbox)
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

    /**
     * One write: the server's answer when it reaches it, else the failure. Offline (network or 503) the same
     * write is queued in the outbox and [queued] shows it; any other failure is shown and changes nothing.
     */
    private fun <T> write(
        call: suspend () -> T,
        queue: suspend () -> Unit,
        queued: (PlanListState) -> PlanListState,
        apply: (PlanListState, T) -> PlanListState,
    ) {
        viewModelScope.launch {
            when (val result = signedIn(onUnauthorized, call)) {
                is Call.Ok -> mutableState.update { apply(it, result.value).copy(failure = null) }
                is Call.Err ->
                    if (result.failure.isOffline) {
                        queue()
                        mutableState.update { queued(it).copy(failure = null) }
                    } else {
                        mutableState.update { it.copy(failure = result.failure) }
                    }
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

/**
 * What the outbox still owes for plans, over the server or mirror rows: a queued delete hides the plan,
 * a queued status patch wins over the stored status. Oldest first, so the last queued patch wins.
 */
private suspend fun queuedPlans(
    plans: List<Plan>,
    outbox: Outbox,
): List<Plan> {
    val deleted =
        outbox
            .pendingPayloads(OutboxKind.DeletePlan, DeletePlanPayload.serializer())
            .map { it.planId }
            .toSet()
    val patches =
        outbox
            .pendingPayloads(OutboxKind.PatchPlan, PatchPlanPayload.serializer())
            .associateBy { it.planId }
    return plans.mapNotNull { plan ->
        if (plan.id in deleted) {
            null
        } else {
            patches[plan.id]?.let { plan.copy(status = it.status, sessionId = it.sessionId) } ?: plan
        }
    }
}

/** A queued routine pause wins over the stored `paused`, the last queued PATCH first. */
private suspend fun queuedTemplates(
    templates: List<Template>,
    outbox: Outbox,
): List<Template> {
    val paused =
        outbox
            .pendingPayloads(OutboxKind.PatchTemplate, PatchTemplatePayload.serializer())
            .associate { it.id to it.paused }
    return templates.map { template -> paused[template.id]?.let { template.copy(paused = it) } ?: template }
}

private val Call<Unit>.offline: Boolean
    get() = this is Call.Err && failure.isOffline

private fun <T> Load<T>.map(change: (T) -> T): Load<T> =
    when (this) {
        is Load.Ready -> Load.Ready(change(value))
        else -> this
    }

private fun PlanListState.hidePlan(id: String): PlanListState {
    val hidden = plans.map { list -> list.filterNot { it.id == id } }
    return copy(plans = hidden)
}
