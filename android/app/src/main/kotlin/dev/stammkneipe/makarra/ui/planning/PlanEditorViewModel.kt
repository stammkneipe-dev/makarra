package dev.stammkneipe.makarra.ui.planning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.data.CreatePlanPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.ReadyWorkout
import dev.stammkneipe.makarra.model.ReadyWorkoutPlan
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.model.appRequestId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the planning form can do, so the screen takes no ViewModel. */
interface PlanEditorActions {
    fun chooseEmpty()

    fun choose(template: Template)

    /** "Letztes Training wiederholen"; [fallbackTitle] when the workout has no notes. */
    fun repeat(
        session: StrengthSession,
        fallbackTitle: String,
    )

    /** One of the "Vorschläge", with the names the screen resolved. */
    fun chooseStarter(
        title: String,
        exercises: List<TemplateExercise>,
    )

    fun edit(change: (PlanDraft) -> PlanDraft)

    fun addExercise()

    fun save()

    fun startNow(plan: Plan)

    fun later()

    fun close()
}

/** Where "Training planen" stands: picking a source, editing, sending, or done. */
sealed interface PlanSheetStep {
    /** Step 1, iOS `PlanSourceList`: own templates, or empty. */
    data object Source : PlanSheetStep

    data class Editing(
        val draft: PlanDraft,
        val saving: Boolean = false,
        val failure: ApiFailure? = null,
    ) : PlanSheetStep

    /** Saved for today: "Jetzt starten" or "Später", like the iOS alert. */
    data class SavedToday(
        val plan: Plan,
    ) : PlanSheetStep

    /** Offline: the plan waits in the outbox and is sent when the server answers. */
    data object Queued : PlanSheetStep

    /** Saved for another day or as a routine: the sheet closes. */
    data object Saved : PlanSheetStep

    /** A ready workout became today's plan; the route starts it like any plan. */
    data class Start(
        val plan: Plan,
    ) : PlanSheetStep
}

/** "Fertige Trainings": the server's list, the one being planned, and a failed plan call. */
data class ReadySource(
    val workouts: List<ReadyWorkout> = emptyList(),
    val planning: String? = null,
    val failure: ApiFailure? = null,
)

/**
 * [lastWorkout] is the newest strength workout with sets, for "Letztes Training wiederholen". [loaded] is
 * true once the server listed the templates; only then may [showsStarters] offer the suggestions.
 */
data class PlanSheetState(
    val step: PlanSheetStep = PlanSheetStep.Source,
    val templates: List<Template> = emptyList(),
    val lastWorkout: StrengthSession? = null,
    val loaded: Boolean = false,
    val ready: ReadySource = ReadySource(),
) {
    /** The suggested starters show only to someone who has no template yet (iOS `showsStarters`). */
    val showsStarters: Boolean
        get() = loaded && templates.isEmpty()
}

/**
 * "Training planen" (iOS `PlanSheet`, `PlanningModel.save`). A plan for one day is `POST /api/plans`; offline
 * (network or 503) the same body is queued as [OutboxKind.CreatePlan] and sent by the flusher with the same
 * `client_request_id`, so it plans once. A weekly save is a routine through the template routes and needs
 * the server. Routine plans themselves stay the server's job.
 */
@Suppress("TooManyFunctions") // One method per list action and source row, like iOS PlanningModel.
class PlanEditorViewModel(
    private val deps: PlanningDeps,
    private val freeTitle: String,
    prefill: PlanDraft? = null,
    /** The day chosen in the Plan tab's week strip; null keeps today. */
    private val plannedOn: CalendarDate? = null,
) : ViewModel() {
    private val mutableState =
        MutableStateFlow(PlanSheetState(step = prefill?.let { PlanSheetStep.Editing(it) } ?: PlanSheetStep.Source))
    val state: StateFlow<PlanSheetState> = mutableState.asStateFlow()

    /** The templates of the source step: the mirror at once, then the server's list when it answers. */
    suspend fun loadTemplates() {
        mutableState.update { it.copy(templates = deps.mirror.templates()) }
        if (signedIn(deps.onUnauthorized) { deps.mirror.refreshTemplates() } is Call.Ok) {
            mutableState.update { it.copy(templates = deps.mirror.templates(), loaded = true) }
        }
        val latest =
            signedIn(deps.onUnauthorized) {
                deps.api.sessions(type = WorkoutType.Strength, includeSwim = false, limit = 1, before = null)
            }
        val last =
            when (latest) {
                is Call.Ok ->
                    latest.value
                        .filterIsInstance<Session.Strength>()
                        .firstOrNull()
                        ?.session
                is Call.Err -> null
            }
        val repeatable = last?.takeIf { session -> session.exercises.any { it.sets.isNotEmpty() } }
        mutableState.update { it.copy(lastWorkout = repeatable) }
        loadReady()
    }

    /** An older server has no route (404): then the section stays empty. */
    private suspend fun loadReady() {
        val listed = signedIn(deps.onUnauthorized) { deps.api.readyWorkouts(deps.locale(), deps.gym()) }
        if (listed is Call.Ok) mutableState.update { it.copy(ready = it.ready.copy(workouts = listed.value)) }
    }

    /**
     * `POST /api/ready-workouts/{id}/plan` for Berlin today. One request id per tap, so a retry of the
     * same call replays instead of planning twice. Needs the server: offline shows the failure.
     */
    fun chooseReady(workout: ReadyWorkout) {
        if (mutableState.value.ready.planning != null) return
        mutableState.update { it.copy(ready = it.ready.copy(planning = workout.id, failure = null)) }
        val body = ReadyWorkoutPlan(DefaultCalendarRules.berlinToday(deps.clock()), appRequestId())
        viewModelScope.launch {
            val sent = signedIn(deps.onUnauthorized) { deps.api.planReadyWorkout(workout.id, body).value }
            mutableState.update { state ->
                val ready = state.ready.copy(planning = null)
                when (sent) {
                    is Call.Ok -> state.copy(step = PlanSheetStep.Start(sent.value), ready = ready)
                    is Call.Err -> state.copy(ready = ready.copy(failure = sent.failure))
                }
            }
        }
    }

    fun repeat(
        session: StrengthSession,
        fallbackTitle: String,
    ) {
        val draft =
            PlanDraft
                .of(PlanSource.Fresh, session.notes ?: fallbackTitle, session.asTemplateExercises())
                .onPlannedDate()
        mutableState.update { it.copy(step = PlanSheetStep.Editing(draft)) }
    }

    fun chooseStarter(
        title: String,
        exercises: List<TemplateExercise>,
    ) {
        val draft = PlanDraft.of(PlanSource.FromStarter, title, exercises).onPlannedDate()
        mutableState.update { it.copy(step = PlanSheetStep.Editing(draft)) }
    }

    fun chooseEmpty() =
        mutableState.update {
            it.copy(step = PlanSheetStep.Editing(PlanDraft.empty(freeTitle).onPlannedDate()))
        }

    fun choose(template: Template) {
        val draft = PlanDraft.from(template).onPlannedDate()
        mutableState.update { it.copy(step = PlanSheetStep.Editing(draft)) }
    }

    /** The chosen day from the week strip, else the draft's own today. */
    private fun PlanDraft.onPlannedDate(): PlanDraft {
        val day = plannedOn ?: return this
        return if (day == DefaultCalendarRules.berlinToday(deps.clock())) {
            copy(timing = PlanTiming.Today, date = null)
        } else {
            copy(timing = PlanTiming.Date, date = day)
        }
    }

    fun edit(change: (PlanDraft) -> PlanDraft) =
        mutableState.update { state ->
            val step = state.step
            if (step is PlanSheetStep.Editing && !step.saving) {
                state.copy(step = step.copy(draft = change(step.draft), failure = null))
            } else {
                state
            }
        }

    fun add(exercise: Exercise) = edit { it.add(exercise) }

    /** Back from "Jetzt starten?" to nothing more to do. */
    fun later() = mutableState.update { it.copy(step = PlanSheetStep.Saved) }

    fun save() {
        val step = mutableState.value.step
        if (step !is PlanSheetStep.Editing || step.saving) return
        val today = DefaultCalendarRules.berlinToday(deps.clock())
        val request = step.draft.request(today) ?: return
        mutableState.update { it.copy(step = step.copy(saving = true, failure = null)) }
        viewModelScope.launch {
            val next =
                when (request) {
                    is PlanRequest.Create -> createPlan(request, today, step.draft)
                    is PlanRequest.CreateRoutine ->
                        routine(step.draft) { deps.api.createTemplate(request.write).value }
                    is PlanRequest.UpdateRoutine ->
                        routine(step.draft) { deps.api.updateTemplate(request.id, request.write) }
                }
            mutableState.update { it.copy(step = next) }
        }
    }

    /** The POST under the flusher lock, so a flush cannot send the queued copy while this one is in flight. */
    private suspend fun createPlan(
        request: PlanRequest.Create,
        today: CalendarDate,
        draft: PlanDraft,
    ): PlanSheetStep {
        var next: PlanSheetStep = PlanSheetStep.Editing(draft)
        // iOS saves a starter as a template before its plan; that needs the server, so offline it fails here.
        val starter = request.starter
        if (starter != null) {
            val saved = signedIn(deps.onUnauthorized) { deps.api.createTemplate(starter) }
            if (saved is Call.Err) return PlanSheetStep.Editing(draft, failure = saved.failure)
        }
        deps.queue.exclusive {
            next =
                when (val sent = signedIn(deps.onUnauthorized) { deps.api.createPlan(request.body).value }) {
                    is Call.Ok ->
                        if (sent.value.plannedOn == today) PlanSheetStep.SavedToday(sent.value) else PlanSheetStep.Saved
                    is Call.Err ->
                        if (sent.failure.isOffline) {
                            deps.queue.outbox.queue(
                                OutboxKind.CreatePlan,
                                CreatePlanPayload.serializer(),
                                CreatePlanPayload(request.body),
                                deps.clock(),
                            )
                            PlanSheetStep.Queued
                        } else {
                            PlanSheetStep.Editing(draft, failure = sent.failure)
                        }
                }
        }
        return next
    }

    private suspend fun routine(
        draft: PlanDraft,
        send: suspend () -> Template,
    ): PlanSheetStep =
        when (val saved = signedIn(deps.onUnauthorized, send)) {
            is Call.Ok -> PlanSheetStep.Saved
            is Call.Err -> PlanSheetStep.Editing(draft, failure = saved.failure)
        }
}
