package dev.stammkneipe.makarra.ui.planning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.data.DeletePlanPayload
import dev.stammkneipe.makarra.data.DeleteTemplatePayload
import dev.stammkneipe.makarra.data.PatchPlanPayload
import dev.stammkneipe.makarra.data.PatchTemplatePayload
import dev.stammkneipe.makarra.data.encodeOutboxPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Template
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** The days the Today list asks for: Berlin today and the six after it (the server plans routines that far). */
private const val DAYS_AHEAD = 6

/** The days one plan list shows. Today asks for today through six days; Plan asks for the displayed week. */
data class PlanRange(
    val from: CalendarDate,
    val to: CalendarDate,
) {
    operator fun contains(date: CalendarDate): Boolean = date.iso in from.iso..to.iso

    companion object {
        /** The default range around [today], the same the Today tab always asked for. */
        fun around(today: CalendarDate): PlanRange = PlanRange(today, DefaultCalendarRules.addDays(today, DAYS_AHEAD))
    }
}

/** A load older than this is refreshed when the Kraft tab comes back (iOS `TrainingModel.maxPlanAge`). */
private val MAX_PLAN_AGE: Duration = Duration.ofHours(1)

/**
 * The count a plan card shows. `GET /api/plans` embeds the exercises, so the count is theirs; a plan
 * whose exercises did not decode shows no count rather than a misleading "Exercises: 0".
 */
internal fun Plan.exerciseCountOrNull(): Int? = exercises.size.takeIf { it > 0 }

/**
 * The plan list: [plans] in [range] (today through six days by default), and the user's [templates].
 * [offline] means both lists are the last mirror because the server did not answer. [failure] is a failed
 * skip, delete, or pause, shown once; the lists stay as they were.
 */
data class PlanListState(
    val today: CalendarDate? = null,
    val range: PlanRange? = null,
    val plans: Load<List<Plan>> = Load.Loading,
    val templates: Load<List<Template>> = Load.Loading,
    /** Read-only triathlon units; empty on a Worker without the route. */
    val endurancePlans: Load<List<EndurancePlan>> = Load.Loading,
    val offline: Boolean = false,
    val failure: ApiFailure? = null,
)

/** What the plan list can do, so the screen takes no ViewModel. */
@Suppress("TooManyFunctions") // One action per card control, like the iOS planning model.
interface PlanListActions {
    fun start(plan: Plan)

    fun skip(plan: Plan)

    fun delete(plan: Plan)

    /** Opens the move sheet for one unit; screens without the sheet leave it. */
    fun move(plan: Plan) = Unit

    /** Opens the editor of a unit before it starts; screens without it leave it. */
    fun edit(plan: Plan) = Unit

    fun newTemplate()

    /** "Training planen": a one-off plan for [date], or today when the screen has no selected day. */
    fun newPlan(date: CalendarDate? = null)

    fun editTemplate(template: Template)

    /** iOS `RoutineViews` swipe "Löschen" after the confirm; offline the delete is queued. */
    fun deleteTemplate(template: Template)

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
@Suppress("TooManyFunctions") // One method per list action and source row, like iOS PlanningModel.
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

    /** The Berlin day the last load split on and when it finished; null before the first, which the screen runs. */
    private var lastLoad: Pair<CalendarDate, Instant>? = null

    /** The range last asked for; null means the Today range, recomputed from the Berlin day each load. */
    private var requested: PlanRange? = null

    /**
     * The last load is out of date. Either the Berlin day moved on, so a plan for the new day would sit under
     * "Demnächst" and could not start, or it is older than [MAX_PLAN_AGE]: the coach or MCP may have added
     * plans meanwhile. False before the first load.
     */
    fun plansStale(): Boolean {
        val (day, at) = lastLoad ?: return false
        val now = clock()
        return DefaultCalendarRules.berlinToday(now) != day || Duration.between(at, now) > MAX_PLAN_AGE
    }

    /**
     * Loads [range], or the last asked range when omitted; the Today tab passes nothing and keeps its
     * today-through-six-days window, the Plan tab passes the displayed week, past or future.
     */
    suspend fun load(range: PlanRange? = requested) {
        requested = range
        // A successful flush removes rows the mirror below may not know about yet; keep them for an
        // offline refresh, or the old mirror would show a deleted plan or an old status again.
        val beforeFlush = outbox.pending()
        // Queued skip, delete, and pause go first, so the server's rows below already have them.
        queue.flush()
        // A row the server refused for good is parked, not applied: an offline refresh must not show
        // its rejected pause or deletion as if it had succeeded.
        val parked = outbox.parked().map { it.entry.id }.toSet()
        val offlineOverlay = beforeFlush.filterNot { it.id in parked }
        val today = DefaultCalendarRules.berlinToday(clock())
        val shown = range ?: PlanRange.around(today)
        if (mutableState.value.range != shown) {
            // Another week: the old week's rows must not stand under the new dates while it loads.
            mutableState.update { it.copy(range = shown, plans = Load.Loading) }
        }
        showMirror(shown)
        val plans = signedIn(onUnauthorized) { mirror.refreshPlans(shown.from, shown.to) }
        val templates = signedIn(onUnauthorized) { mirror.refreshTemplates() }
        val shownPlans =
            plans
                .orMirror { mirroredPlans(shown) }
                .withQueuedPlans(if (plans.offline) offlineOverlay else emptyList())
        val shownTemplates =
            templates
                .orMirror { mirror.templates() }
                .withQueuedTemplates(if (templates.offline) offlineOverlay else emptyList())
        val enduranceCall = signedIn(onUnauthorized) { mirror.refreshEndurance(shown.from, shown.to) }
        val endurance: Load<List<EndurancePlan>> =
            when (enduranceCall) {
                is Call.Ok -> Load.Ready(mirroredEndurance(shown))
                is Call.Err ->
                    when {
                        enduranceCall.failure is ApiFailure.NotFound -> Load.Ready(emptyList())
                        enduranceCall.failure.isOffline -> Load.Ready(mirroredEndurance(shown))
                        else -> Load.Failed(enduranceCall.failure)
                    }
            }
        mutableState.update {
            it.copy(
                today = today,
                range = shown,
                plans = shownPlans,
                templates = shownTemplates,
                endurancePlans = endurance,
                offline = plans.offline || templates.offline || enduranceCall.offline,
            )
        }
        lastLoad = today to clock()
    }

    /** Patches the plan to `skipped`; offline the PATCH is queued and the card shows the new status. */
    fun skip(planId: String) =
        write(
            call = {
                val saved = api.updatePlanStatus(planId, PlanStatus.Skipped, null)
                val payload = PatchPlanPayload(planId, PlanStatus.Skipped, null)
                supersedePlan(
                    outbox,
                    clock(),
                    planId,
                    OutboxKind.PatchPlan,
                    encodeOutboxPayload(PatchPlanPayload.serializer(), payload),
                )
                saved
            },
            enqueue = {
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
            call = {
                api.deletePlan(planId)
                val payload = DeletePlanPayload(planId)
                supersedePlan(
                    outbox,
                    clock(),
                    planId,
                    OutboxKind.DeletePlan,
                    encodeOutboxPayload(DeletePlanPayload.serializer(), payload),
                )
            },
            enqueue = {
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
        call = {
            val saved = api.updateTemplate(template.id, template.toWrite().copy(paused = paused))
            supersedeTemplate(outbox, clock(), saved)
            saved
        },
        enqueue = {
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

    /** Deletes the template or routine; offline the DELETE is queued and the row leaves the list. */
    fun deleteTemplate(template: Template) =
        write(
            call = {
                api.deleteTemplate(template.id)
                val payload = DeleteTemplatePayload(template.id)
                val replacement =
                    OutboxEntry(
                        LocalId.random(),
                        OutboxKind.DeleteTemplate,
                        encodeOutboxPayload(DeleteTemplatePayload.serializer(), payload),
                        clock(),
                        attempts = 0,
                    )
                // Like a plan delete: a queued pause of this template is replaced by the delete, so a stale row
                // cannot land after it. The replayed delete is a 404, which the flusher drops.
                outbox.supersede({ it.templateTarget() == template.id }, replacement)
            },
            enqueue = {
                val payload = DeleteTemplatePayload(template.id)
                outbox.queue(OutboxKind.DeleteTemplate, DeleteTemplatePayload.serializer(), payload, clock())
            },
            queued = { state -> state.hideTemplate(template.id) },
            apply = { state, _ -> state.hideTemplate(template.id) },
        )

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    private suspend fun Load<List<Plan>>.withQueuedPlans(extra: List<OutboxEntry>): Load<List<Plan>> =
        if (this is Load.Ready) Load.Ready(queuedPlans(value, extra.ifEmpty { outbox.pending() })) else this

    private suspend fun Load<List<Template>>.withQueuedTemplates(extra: List<OutboxEntry>): Load<List<Template>> =
        if (this is Load.Ready) Load.Ready(queuedTemplates(value, extra.ifEmpty { outbox.pending() })) else this

    /** The mirror before the server answers; an empty mirror keeps the spinner, it may be a first start. */
    private suspend fun showMirror(range: PlanRange) {
        val pending = outbox.pending()
        val plans = queuedPlans(mirroredPlans(range), pending)
        val templates = queuedTemplates(mirror.templates(), pending)
        mutableState.update {
            it.copy(
                range = range,
                plans = if (plans.isEmpty()) it.plans else Load.Ready(plans),
                templates = if (templates.isEmpty()) it.templates else Load.Ready(templates),
            )
        }
    }

    /** The mirror may be from another week: only [range], oldest first. */
    private suspend fun mirroredPlans(range: PlanRange): List<Plan> =
        mirror.plans().filter { it.plannedOn in range }.sortedBy { it.plannedOn.iso }

    private suspend fun mirroredEndurance(range: PlanRange): List<EndurancePlan> =
        mirror.endurancePlans().filter { it.plannedOn in range }.sortedBy { it.plannedOn.iso }

    /**
     * One write: the server's answer when it reaches it, else the failure. Offline (network or 503) the same
     * write is queued in the outbox and [queued] shows it; any other failure is shown and changes nothing.
     */
    private fun <T> write(
        call: suspend () -> T,
        enqueue: suspend () -> Unit,
        queued: (PlanListState) -> PlanListState,
        apply: (PlanListState, T) -> PlanListState,
    ) {
        viewModelScope.launch {
            queue.exclusive {
                when (val result = signedIn(onUnauthorized, call)) {
                    is Call.Ok -> mutableState.update { apply(it, result.value).copy(failure = null) }
                    is Call.Err ->
                        if (result.failure.isOffline) {
                            enqueue()
                            mutableState.update { queued(it).copy(failure = null) }
                        } else {
                            mutableState.update { it.copy(failure = result.failure) }
                        }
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
private fun queuedPlans(
    plans: List<Plan>,
    pending: List<OutboxEntry>,
): List<Plan> {
    val deleted =
        pending
            .filter { it.kind == OutboxKind.DeletePlan }
            .mapNotNull { decodeOutboxPayload(DeletePlanPayload.serializer(), it.payloadJson)?.planId }
            .toSet()
    val patches =
        pending
            .filter { it.kind == OutboxKind.PatchPlan }
            .mapNotNull { decodeOutboxPayload(PatchPlanPayload.serializer(), it.payloadJson) }
            .associateBy { it.planId }
    return plans.mapNotNull { plan ->
        if (plan.id in deleted) {
            null
        } else {
            patches[plan.id]?.let { plan.copy(status = it.status, sessionId = it.sessionId) } ?: plan
        }
    }
}

/**
 * A direct online write is newer than anything queued for the same target. A delete supersedes every older
 * plan intent; any other write only supersedes its own kind, so a queued delete survives a stale card's skip
 * (there is no explicit undo). Superseding is one Room transaction and queues the authoritative value once,
 * so an in-flight stale row cannot win the replay.
 */
private suspend fun supersedePlan(
    outbox: Outbox,
    at: Instant,
    planId: String,
    kind: OutboxKind,
    payloadJson: String,
) {
    val kinds =
        when (kind) {
            OutboxKind.DeletePlan -> setOf(OutboxKind.PatchPlan, OutboxKind.DeletePlan)
            else -> setOf(kind)
        }
    val replacement = OutboxEntry(LocalId.random(), kind, payloadJson, at, attempts = 0)
    outbox.supersede({ entry -> entry.kind in kinds && entry.planTarget() == planId }, replacement)
}

private fun OutboxEntry.planTarget(): String? =
    when (kind) {
        OutboxKind.PatchPlan -> decodeOutboxPayload(PatchPlanPayload.serializer(), payloadJson)?.planId
        OutboxKind.DeletePlan -> decodeOutboxPayload(DeletePlanPayload.serializer(), payloadJson)?.planId
        else -> null
    }

/** The same supersede rule for a routine; the queued snapshot is the full template write. */
private suspend fun supersedeTemplate(
    outbox: Outbox,
    at: Instant,
    saved: Template,
) {
    val payload = PatchTemplatePayload.of(saved.id, saved.toWrite())
    val replacement =
        OutboxEntry(
            LocalId.random(),
            OutboxKind.PatchTemplate,
            encodeOutboxPayload(PatchTemplatePayload.serializer(), payload),
            at,
            attempts = 0,
        )
    outbox.supersede(
        { entry ->
            entry.kind == OutboxKind.PatchTemplate &&
                decodeOutboxPayload(PatchTemplatePayload.serializer(), entry.payloadJson)?.id == saved.id
        },
        replacement,
    )
}

private val Call<Unit>.offline: Boolean
    get() = this is Call.Err && failure.isOffline

internal fun <T> Load<T>.map(change: (T) -> T): Load<T> =
    when (this) {
        is Load.Ready -> Load.Ready(change(value))
        else -> this
    }

private fun PlanListState.hidePlan(id: String): PlanListState {
    val hidden = plans.map { list -> list.filterNot { it.id == id } }
    return copy(plans = hidden)
}
