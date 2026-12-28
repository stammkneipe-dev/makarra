package dev.stammkneipe.makarra.ui.training

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWarmupRules
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.FloatingAction
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.NewSet
import dev.stammkneipe.makarra.model.NewStrengthSession
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlateSettings
import dev.stammkneipe.makarra.model.ReduceResult
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetEntryInput
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.WarmupRules
import dev.stammkneipe.makarra.model.WatchEnding
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WorkoutCommand
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutEffect
import dev.stammkneipe.makarra.model.WorkoutReducer
import dev.stammkneipe.makarra.model.appRequestId
import dev.stammkneipe.makarra.model.exercisesNeedingWeight
import dev.stammkneipe.makarra.model.floatingAction
import dev.stammkneipe.makarra.model.linkIssue
import dev.stammkneipe.makarra.model.prefill
import dev.stammkneipe.makarra.training.EffectHandler
import dev.stammkneipe.makarra.training.FinishOutcome
import dev.stammkneipe.makarra.training.Finisher
import dev.stammkneipe.makarra.training.PlanLock
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.wear.WatchTransportException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/**
 * The Kraft tab's one screen state: no draft yet read, no workout, or the workout in progress. [notice] is
 * shown once, until [LiveWorkoutViewModel.dismissNotice].
 */
sealed interface LiveState {
    data object Loading : LiveState

    data class Idle(
        val notice: LiveNotice? = null,
    ) : LiveState

    /** [finishing] while the POST runs; the buttons are disabled then. */
    data class Active(
        val draft: WorkoutDraft,
        val notice: LiveNotice? = null,
        val finishing: Boolean = false,
    ) : LiveState

    /**
     * Just posted (#172): the draft is gone, but its session stays so the card can be shared. [week] is
     * the week of [session] as the server counts it, or null when it could not be read — then the card
     * shows no ring. [session] carries the server id when the finisher reported it; [savedOnServer] says so,
     * and only then can it become a template.
     */
    data class Posted(
        val session: StrengthSession,
        val title: String,
        val week: WeekStat? = null,
        val notice: LiveNotice? = null,
        val savedOnServer: Boolean = false,
    ) : LiveState
}

/** A message for the user that is not part of the draft. */
sealed interface LiveNotice {
    /** "Mit nächster Übung verbinden" was refused; [message] is the domain's English text (issue #158). */
    data class LinkRefused(
        val message: String,
    ) : LiveNotice

    /** Finish with nothing done: the draft stays. */
    data object NothingToPost : LiveNotice

    /** The POST failed; the draft and its request id stay for the next try. */
    data class FinishFailed(
        val failure: ApiFailure,
    ) : LiveNotice

    /** The session is stored, but the server refused to mark the plan done (e.g. 409). Shown once. */
    data class PlanNotUpdated(
        val message: String,
    ) : LiveNotice
}

private const val MIN_RPE = 1.0
private const val MAX_RPE = 10.0
private const val MIN_RIR = 0
private const val MAX_RIR = 10

/**
 * The live workout (issue #155, ADR-020). Every action runs the reducer on the current draft, saves the
 * result, publishes it, then hands the effect to [effects]. Actions run one at a time, in order.
 */
@Suppress("TooManyFunctions", "LongParameterList") // One public method per user action (issues #155–#159).
class LiveWorkoutViewModel(
    private val drafts: DraftStore,
    private val reducer: WorkoutReducer,
    private val clock: () -> Instant,
    private val effects: EffectHandler = EffectHandler.None,
    private val prefs: TrainingPrefs = TrainingPrefs.Defaults,
    private val finisher: Finisher? = null,
    // #168: publishes every saved draft (and null when it is gone) to the watch Data Layer item.
    // The app graph passes its PhoneWatchLink.publish; the default publishes nothing (tests, previews).
    private val onDraftChanged: suspend (WorkoutDraft?) -> Unit = {},
    // #169: publishes Saved/Discarded when a watch-recorded workout ends on the phone, so the watch
    // sends its heart series (saved) or drops its exercise (discarded). The app graph passes
    // PhoneWatchLink.publishEnded; the default publishes nothing.
    private val onEnded: suspend (WatchEnding) -> Unit = {},
    // #253: one lock for this screen's changes and the watch link's applies, so a watch tap and a
    // phone tap cannot overwrite each other in the store. The app graph passes the link's lock.
    private val lock: Mutex = Mutex(),
    // ADR-029: the last mirrored profile's plate settings, read once at start; offline the
    // mirror answers from its last stored profile. Tests and previews keep the defaults.
    private val plates: suspend () -> PlateSettings = { PlateSettings() },
    // #125: the progression hint's weight for one catalog id, null offline or without history. The app
    // graph asks `GET /api/exercises/{id}/progression`; tests and previews prefill nothing.
    private val suggestedWeight: suspend (String) -> Double? = { null },
    // The server lock of a planned unit: start before the workout, cancel after a discard (never on finish).
    private val planLock: PlanLock = PlanLock.None,
) : ViewModel() {
    // One start or discard at a time, so a discard reads the started_at the start just stored.
    private val planLockMutex = Mutex()

    /** The week of a just-posted session for the share card (#172); the app graph sets it. */
    internal var loadWeek: suspend (CalendarDate) -> WeekStat? = { null }
    private val mutableState = MutableStateFlow<LiveState>(LiveState.Loading)
    val state: StateFlow<LiveState> = mutableState

    /** Bar and plates for the barbell hints (ADR-029); defaults until the mirror answers. */
    private val mutablePlates = MutableStateFlow(PlateSettings())
    val plateSettings: StateFlow<PlateSettings> = mutablePlates

    /** #373: the device-only keep-screen-on switch, read from [prefs] and shown by the live screen. */
    private val mutableKeepScreenOn = MutableStateFlow(TrainingPrefs.KEEP_SCREEN_ON_DEFAULT)
    val keepScreenOn: StateFlow<Boolean> = mutableKeepScreenOn

    private val warmups: WarmupRules = DefaultWarmupRules

    /** The running weight prefill; the next one waits for it, like iOS `prefilling`. */
    private var prefilling: Job? = null

    init {
        viewModelScope.launch { mutablePlates.value = plates() }
        viewModelScope.launch { mutableKeepScreenOn.value = prefs.keepScreenOn() }
        viewModelScope.launch {
            lock.withLock {
                val draft = stored()
                mutableState.value = if (draft == null) LiveState.Idle() else LiveState.Active(draft)
                // A draft from before process death gets its service and alarm back.
                if (draft != null) effects.handle(WorkoutEffect.None, draft)
                // Initial sync (#168): a watch opened now sees the restored draft, not a stale one.
                publishWatch(draft)
            }
        }
    }

    /** Refused while a workout exists; the screen hides the button then. */
    fun startFree(
        title: String,
        today: CalendarDate,
    ) {
        begin { reducer.free(today, appRequestId(), title, clock()) }
    }

    fun startPlan(
        plan: Plan,
        today: CalendarDate,
    ) {
        // The accepted begin, not a blind load: its save may still be suspended in the recorder.
        val opened = begin { reducer.fromPlan(plan, today, appRequestId(), clock()) }
        prefillWeights()
        viewModelScope.launch {
            // The whole planned chain is serialized: begin, server start and binding, discard, next start.
            planLockMutex.withLock {
                val draft = opened.await()?.takeIf { it.planId == plan.id } ?: return@withLock
                val startedAt = planLock.started(plan.id) ?: return@withLock
                // Under the workout lock, on the current draft: a set toggled meanwhile is kept.
                lock.withLock {
                    val active = mutableState.value
                    if (active is LiveState.Active && active.draft.clientRequestId == draft.clientRequestId) {
                        val bound = active.draft.copy(planStartedAt = startedAt)
                        mutableState.value = active.copy(draft = bound)
                        drafts.save(bound)
                    }
                }
            }
        }
    }

    /** Starts a free workout pre-filled with a built session (issue #285), the normal live path. */
    fun startWith(
        exercises: List<Exercise>,
        title: String,
        today: CalendarDate,
    ) {
        begin {
            exercises.fold(reducer.free(today, appRequestId(), title, clock())) { draft, exercise ->
                reducer.addExercise(draft, exercise)
            }
        }
        prefillWeights()
    }

    fun toggle(
        exerciseId: LocalId,
        setId: LocalId,
    ) = command(WorkoutCommand.ToggleSet(exerciseId, setId))

    /** Values outside the API bounds are ignored, so the set keeps its previous reps and weight. */
    fun edit(
        exerciseId: LocalId,
        setId: LocalId,
        reps: Int,
        weightKg: Double?,
    ) {
        if (reps !in 1..SetEntryInput.MAX_REPS) return
        if (weightKg != null && weightKg !in 0.0..SetEntryInput.MAX_WEIGHT_KG) return
        command(WorkoutCommand.EditSet(exerciseId, setId, reps, weightKg))
    }

    /** Set type, RPE or RIR of an open set (issue #288); the values are clamped to the API's ranges. */
    fun editEffort(
        exerciseId: LocalId,
        setId: LocalId,
        setType: SetType,
        rpe: Double?,
        rir: Int?,
    ) {
        command(
            WorkoutCommand.EditSetEffort(
                exerciseId,
                setId,
                setType,
                rpe?.coerceIn(MIN_RPE, MAX_RPE),
                rir?.coerceIn(MIN_RIR, MAX_RIR),
            ),
        )
    }

    /** Removes one open set; a done set or the exercise's last set is kept. */
    fun removeSet(
        exerciseId: LocalId,
        setId: LocalId,
    ) = command(WorkoutCommand.RemoveSet(exerciseId, setId))

    fun skipRest() = command(WorkoutCommand.SkipRest)

    /** Ignored by the reducer while another stopwatch runs (issue #157). */
    fun startStopwatch(
        exerciseId: LocalId,
        setId: LocalId,
    ) = command(WorkoutCommand.StartStopwatch(exerciseId, setId))

    /** Writes the elapsed seconds and completes the set; no running stopwatch is a no-op. */
    fun completeStopwatch() = command(WorkoutCommand.CompleteStopwatch)

    /**
     * The floating bar's button (iOS `TrainingModel.perform`, #227): the same commands as the set rows, so
     * rest, notification and watch follow as if the row was tapped. A tap the draft has moved past (a double
     * tap, a watch tap in between) does nothing, instead of acting on another set or unchecking this one.
     * [FloatingAction.Finish] is left to the screen, which asks first.
     */
    fun perform(action: FloatingAction) =
        change { draft ->
            if (draft.floatingAction != action) return@change ReduceResult(draft, WorkoutEffect.None)
            val command =
                when (action) {
                    is FloatingAction.CompleteNext ->
                        WorkoutCommand.ToggleSet(action.target.exerciseId, action.target.setId)
                    is FloatingAction.StartStopwatch ->
                        WorkoutCommand.StartStopwatch(action.target.exerciseId, action.target.setId)
                    FloatingAction.StopStopwatch -> WorkoutCommand.CompleteStopwatch
                    FloatingAction.Finish, FloatingAction.None -> null
                }
            if (command == null) ReduceResult(draft, WorkoutEffect.None) else reducer.reduce(draft, command, clock())
        }

    /** A bike exercise is a session of its own and is not added. With the warm-up setting on, the ramp follows. */
    fun addExercise(exercise: Exercise) {
        if (exercise.kind == ExerciseKind.Bike) return
        change { draft ->
            val added = reducer.addExercise(draft, exercise)
            val last = added.exercises.lastOrNull()
            val ramp = last != null && added !== draft && prefs.suggestWarmups()
            val next = if (ramp && last != null) reducer.suggestWarmups(added, last.id, warmups) else added
            ReduceResult(next, WorkoutEffect.None)
        }
        prefillWeights()
    }

    /** Refused groups (cardio, more than four) leave the draft and show the domain's message once. */
    fun linkWithNext(exerciseId: LocalId) {
        viewModelScope.launch {
            lock.withLock {
                val current = mutableState.value
                if (current !is LiveState.Active) return@withLock
                val issue = linkIssue(current.draft, exerciseId)
                if (issue != null) {
                    mutableState.value = current.copy(notice = LiveNotice.LinkRefused(issue.message))
                    return@withLock
                }
                apply(current, ReduceResult(reducer.linkWithNext(current.draft, exerciseId), WorkoutEffect.None))
            }
        }
    }

    fun unlink(exerciseId: LocalId) = edit { draft -> reducer.unlink(draft, exerciseId) }

    fun suggestWarmups(exerciseId: LocalId) = edit { draft -> reducer.suggestWarmups(draft, exerciseId, warmups) }

    fun toggleWarmup(
        exerciseId: LocalId,
        setId: LocalId,
    ) = edit { draft -> reducer.toggleWarmup(draft, exerciseId, setId) }

    /** Appends a work set copied from the last work set; cardio and the server's cap change nothing. */
    fun addWorkSet(exerciseId: LocalId) = edit { draft -> reducer.addWorkSet(draft, exerciseId) }

    /** Adds a warm-up after the last warm-up; cardio and the server's cap change nothing. */
    fun addWarmupSet(exerciseId: LocalId) = edit { draft -> reducer.addWarmupSet(draft, exerciseId) }

    /** Sets the rest of the open work sets, clamped to 0…900. */
    fun setRest(
        exerciseId: LocalId,
        seconds: Int,
    ) = edit { draft -> reducer.setRest(draft, exerciseId, seconds) }

    /** "Wie Satz davor": reps and weight of the previous work set into this open one. */
    fun copyPrevious(
        exerciseId: LocalId,
        setId: LocalId,
    ) = edit { draft -> reducer.copyPrevious(draft, exerciseId, setId) }

    /** Moves an exercise or its superset block; a running rest and stopwatch keep going. */
    fun moveExercise(
        exerciseId: LocalId,
        move: ExerciseMove,
    ) = edit { draft -> reducer.moveExercise(draft, exerciseId, move) }

    /** Replaces the exercise of this workout only (issue #276); the plan and its progression stay. */
    fun swapExercise(
        exerciseId: LocalId,
        exercise: Exercise,
    ) {
        edit { draft -> reducer.swapExercise(draft, exerciseId, exercise) }
        prefillWeights()
    }

    /**
     * Port of iOS `TrainingModel.prefillWeights()` (#125): fills the empty work weights of each exercise from
     * its progression hint. It reads the targets after the queued edits, asks outside the lock, and writes
     * each hint as its own change, so a weight typed meanwhile, a swap, or a new workout wins.
     */
    private fun prefillWeights() {
        val previous = prefilling
        prefilling =
            viewModelScope.launch {
                previous?.join()
                val current = lock.withLock { (mutableState.value as? LiveState.Active)?.draft } ?: return@launch
                val requestId = current.clientRequestId
                for (target in current.exercisesNeedingWeight) {
                    val kg = suggestedWeight(target.exerciseId) ?: continue
                    change { draft ->
                        val sameWorkout = draft.clientRequestId == requestId
                        val next = if (sameWorkout) draft.prefill(target.id, target.exerciseId, kg) else draft
                        ReduceResult(next, WorkoutEffect.None)
                    }
                }
            }
    }

    /**
     * Posts the workout (issue #159). Posted: the draft is gone, the service stops, the screen is idle.
     * Otherwise the draft stays and the screen says why.
     */
    fun finish() {
        val end = finisher ?: return
        viewModelScope.launch {
            lock.withLock {
                val current = mutableState.value
                if (current !is LiveState.Active) return@withLock
                mutableState.value = current.copy(finishing = true, notice = null)
                when (val outcome = end.finish()) {
                    FinishOutcome.Posted -> {
                        val notice = end.takePlanNotice()?.let(LiveNotice::PlanNotUpdated)
                        val serverId = end.takePostedSessionId()
                        // #172: keep the posted session for the share card; a body-less post goes idle.
                        val body = reducer.newWorkout(current.draft)
                        mutableState.value =
                            if (body == null) {
                                LiveState.Idle(notice)
                            } else {
                                LiveState.Posted(
                                    postedSession(current.draft, body, serverId),
                                    current.draft.title,
                                    loadWeek(body.performedOn),
                                    notice,
                                    savedOnServer = serverId != null,
                                )
                            }
                        effects.handle(WorkoutEffect.DraftCleared, null)
                        if (current.draft.recorder == HealthRecorder.Watch) {
                            publishEnded(WatchEnding.Saved(clock()))
                        } else {
                            publishWatch(null)
                        }
                    }
                    FinishOutcome.NothingToPost ->
                        mutableState.value = current.copy(notice = LiveNotice.NothingToPost)
                    is FinishOutcome.Failed ->
                        mutableState.value = current.copy(notice = LiveNotice.FinishFailed(outcome.failure))
                }
            }
        }
    }

    /** Deletes the draft without posting anything. */
    fun discard() {
        val end = finisher ?: return
        viewModelScope.launch {
            // The cancel runs inside this mutex too: a same-plan restart waits until the old session
            // is released, so it cannot replay the old started_at and lose its lock to a late cancel.
            planLockMutex.withLock {
                val released =
                    lock.withLock {
                        val current = mutableState.value
                        if (current !is LiveState.Active) return@launch
                        val planId = current.draft.planId
                        val startedAt = current.draft.planStartedAt
                        end.discard()
                        mutableState.value = LiveState.Idle()
                        effects.handle(WorkoutEffect.Discarded, null)
                        if (current.draft.recorder == HealthRecorder.Watch) {
                            publishEnded(WatchEnding.Discarded(clock()))
                        } else {
                            publishWatch(null)
                        }
                        planId to startedAt
                    }
                // Outside the workout lock, so the network never holds it. No binding, no cancel.
                val (planId, startedAt) = released
                if (planId != null && startedAt != null) planLock.discarded(planId, startedAt)
            }
        }
    }

    /**
     * Takes the draft the watch link just applied or acked into the store (#253, issue #169): the
     * screen shows it under the same lock as its own changes and re-runs its effects (rest alarm,
     * service), but publishes nothing — the link already answered the watch, and the store stays
     * the one source of the draft. A local finish already in `Posted` wins over a late tap.
     */
    suspend fun refreshFromWatch(applied: WorkoutDraft?) {
        lock.withLock {
            when (val current = mutableState.value) {
                is LiveState.Active ->
                    if (applied != null &&
                        applied.clientRequestId == current.draft.clientRequestId &&
                        applied != current.draft
                    ) {
                        mutableState.value = current.copy(draft = applied)
                        effects.handle(WorkoutEffect.None, applied)
                    }
                is LiveState.Idle ->
                    if (applied != null) {
                        mutableState.value = LiveState.Active(applied)
                        effects.handle(WorkoutEffect.None, applied)
                    }
                else -> Unit
            }
        }
    }

    fun dismissNotice() {
        mutableState.value =
            when (val current = mutableState.value) {
                LiveState.Loading -> current
                is LiveState.Idle -> current.copy(notice = null)
                is LiveState.Active -> current.copy(notice = null)
                is LiveState.Posted -> current.copy(notice = null)
            }
    }

    /** #373: the quick switch of the live screen; the setting stays on this device. */
    fun setKeepScreenOn(on: Boolean) {
        viewModelScope.launch {
            prefs.setKeepScreenOn(on)
            mutableKeepScreenOn.value = on
        }
    }

    /** Rereads the setting after it changed in Einstellungen; the live screen calls this on resume. */
    fun refreshKeepScreenOn() {
        viewModelScope.launch { mutableKeepScreenOn.value = prefs.keepScreenOn() }
    }

    /** Leaves the share card (#172) for the idle start screen; a notice rides along until dismissed. */
    fun dismissShare() {
        val current = mutableState.value
        if (current is LiveState.Posted) mutableState.value = LiveState.Idle(current.notice)
    }

    /** A draft edit that is not a [WorkoutCommand]; it has no effect. */
    private fun edit(step: (WorkoutDraft) -> WorkoutDraft) {
        change { draft -> ReduceResult(step(draft), WorkoutEffect.None) }
    }

    private fun command(command: WorkoutCommand) = change { draft -> reducer.reduce(draft, command, clock()) }

    /**
     * Starts a workout unless one exists. The deferred completes with the saved draft, or null when
     * the screen was not idle: a planned start waits for that answer instead of loading the draft
     * before its save (which suspends in the recorder) has happened.
     */
    private fun begin(make: () -> WorkoutDraft): Deferred<WorkoutDraft?> =
        viewModelScope.async {
            lock.withLock {
                if (mutableState.value !is LiveState.Idle) return@withLock null
                val draft = make().copy(recorder = prefs.recorder())
                drafts.save(draft)
                mutableState.value = LiveState.Active(draft)
                effects.handle(WorkoutEffect.None, draft)
                publishWatch(draft)
                draft
            }
        }

    /** Runs [step] on the open draft, saves, publishes, then hands the effect on. No draft: no-op. */
    private fun change(step: suspend (WorkoutDraft) -> ReduceResult) {
        viewModelScope.launch {
            lock.withLock {
                val current = mutableState.value
                if (current is LiveState.Active) apply(current, step(current.draft))
            }
        }
    }

    private suspend fun apply(
        current: LiveState.Active,
        result: ReduceResult,
    ) {
        val changed = result.draft != current.draft
        if (changed) drafts.save(result.draft)
        mutableState.value = current.copy(draft = result.draft)
        effects.handle(result.effect, result.draft)
        if (changed) publishWatch(result.draft)
    }

    /** Publishes an ending to the watch (#169). A Data Layer failure loses nothing durable. */
    private suspend fun publishEnded(ending: WatchEnding) {
        try {
            onEnded(ending)
        } catch (failure: CancellationException) {
            throw failure
        } catch (ignored: WatchTransportException) {
            // No connected watch; the workout itself is already finished or discarded.
        } catch (ignored: IllegalStateException) {
            // Play Services unavailable on this device.
        }
    }

    /** Publishes to the watch (#168). A Data Layer failure loses nothing: the next change republishes. */
    private suspend fun publishWatch(draft: WorkoutDraft?) {
        try {
            onDraftChanged(draft)
        } catch (failure: CancellationException) {
            throw failure
        } catch (ignored: WatchTransportException) {
            // No connected watch or Data Layer hiccup; the draft itself is already saved.
        } catch (ignored: IllegalStateException) {
            // Play Services unavailable on this device; the workout continues without the watch.
        }
    }

    /** A stored draft this version cannot read counts as none; starting a new workout replaces the row. */
    private suspend fun stored(): WorkoutDraft? =
        try {
            drafts.load()
        } catch (ignored: IllegalStateException) {
            null
        }
}

/**
 * The posted body as a [StrengthSession] for the share card (#172): names come from the draft. [serverId] is
 * the id the server gave the session; without it the request id stands in, which only the share card reads.
 */
private fun postedSession(
    draft: WorkoutDraft,
    body: NewStrengthSession,
    serverId: String?,
): StrengthSession {
    fun sets(
        from: List<NewSet>,
        prefix: String,
    ): List<SetEntry> =
        from.mapIndexed { index, set ->
            SetEntry(
                id = "$prefix-${index + 1}",
                setNumber = index + 1,
                reps = set.reps,
                weightKg = set.weightKg,
                durationS = set.durationS,
                distanceM = set.distanceM,
                level = set.level,
                warmup = set.warmup,
                setType = set.setType,
                rpe = set.rpe,
                rir = set.rir,
            )
        }
    return StrengthSession(
        id = serverId ?: body.clientRequestId,
        clientRequestId = body.clientRequestId,
        performedOn = body.performedOn,
        notes = body.notes,
        exercises =
            body.exercises.mapIndexed { index, exercise ->
                val named = draft.exercises.firstOrNull { it.exerciseId == exercise.exerciseId }
                SessionExercise(
                    id = "${exercise.exerciseId}-${index + 1}",
                    exerciseId = exercise.exerciseId,
                    exerciseName = named?.name ?: exercise.exerciseId,
                    exerciseNameDe = null,
                    exerciseDisplayName = named?.name ?: exercise.exerciseId,
                    exerciseMeasure = named?.measure ?: ExerciseMeasure.Reps,
                    position = index,
                    notes = exercise.notes ?: named?.notes,
                    superset = exercise.superset,
                    warmupSets = sets(exercise.warmupSets, "warmup"),
                    sets = sets(exercise.sets, "set"),
                )
            },
        createdAt = draft.startedAt?.toString().orEmpty(),
        updatedAt = draft.startedAt?.toString().orEmpty(),
    )
}
