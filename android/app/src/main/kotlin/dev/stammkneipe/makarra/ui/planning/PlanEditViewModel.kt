package dev.stammkneipe.makarra.ui.planning
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanEditing
import dev.stammkneipe.makarra.model.PlanSeriesApplyRequest
import dev.stammkneipe.makarra.model.PlanSeriesPreviewRequest
import dev.stammkneipe.makarra.model.ProgramRunPatch
import dev.stammkneipe.makarra.model.SeriesChange
import dev.stammkneipe.makarra.model.SeriesPreview
import dev.stammkneipe.makarra.model.SeriesSource
import dev.stammkneipe.makarra.model.Weekday
import dev.stammkneipe.makarra.model.asSeriesExercise
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val DAYS_PER_WEEK = 7

/** One "Verschieben" sheet: the unit, its allowed days, the chosen one, and why it may be blocked. */
data class MoveDraft(
    val plan: Plan,
    val targets: List<CalendarDate>,
    val date: CalendarDate? = null,
    val blocked: Plan? = null,
    val sending: Boolean = false,
)

/** A preview and the exact request it belongs to: apply sends that request with its revision. */
data class SeriesPreviewShown(
    val request: PlanSeriesPreviewRequest,
    val preview: SeriesPreview,
)

/** Where a series change reaches: one week, or the series itself. No unchecked middle state. */
enum class SeriesScope {
    Week,
    Permanent,
}

/** One "Anpassen" sheet: the series it may change, the chosen one, its days, scope, and preview. */
data class AdjustDraft(
    val series: List<SeriesRef>,
    val chosen: Int = 0,
    val days: Set<Weekday> = series.firstOrNull()?.days.orEmpty(),
    val scope: SeriesScope = SeriesScope.Permanent,
    val canWeekScope: Boolean = false,
    val canPreview: Boolean = false,
    val weekStart: CalendarDate,
    val weekEnd: CalendarDate,
    /** The series' units in the current week, offered as explicit skips for a frequency reduction. */
    val week: List<Plan> = emptyList(),
    val skips: Set<String> = emptySet(),
    val shown: SeriesPreviewShown? = null,
    val sending: Boolean = false,
) {
    val current: SeriesRef? get() = series.getOrNull(chosen)

    val changed: Boolean get() = current?.days != days
}

/** The editor of one unit before it starts: the draft, its scopes, the chosen one, and any preview. */
data class UnitDraft(
    val plan: Plan,
    val draft: PlanDraft,
    val scopes: List<EditScope>,
    val scope: EditScope = EditScope.Unit,
    val dirty: Boolean = false,
    val sending: Boolean = false,
    val shown: SeriesPreviewShown? = null,
    /** The capability the scope list was built from, so a week save cannot slip through later. */
    val weekScope: Boolean = false,
)

/** The three plan-edit sheets and their shared failure and notice. */
data class PlanEditState(
    val move: MoveDraft? = null,
    val adjust: AdjustDraft? = null,
    val unit: UnitDraft? = null,
    val capabilities: PlanEditing? = null,
    val failure: ApiFailure? = null,
    val notice: Int? = null,
)

/**
 * Moves one unit, changes a series' training days, and edits a unit before it starts. Every write is
 * revision-guarded: the plan's `updated_at` for a unit, the preview's revision for a series. A series
 * change is previewed first and applied only under that same revision; `week_start` limits it to one
 * week, so a week choice never silently becomes a permanent one.
 */
@Suppress("TooManyFunctions") // One method per sheet, its fields, and its two server steps.
class PlanEditViewModel(
    private val deps: PlanningDeps,
    private val reload: () -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow(PlanEditState())
    val state: StateFlow<PlanEditState> = mutableState.asStateFlow()

    fun loadCapabilities() {
        viewModelScope.launch {
            val editing = deps.capabilities()
            mutableState.update { state ->
                state.copy(capabilities = editing)
            }
        }
    }

    // Move

    fun openMove(
        plan: Plan,
        today: CalendarDate,
    ) {
        val targets = moveTargets(plan, today)
        mutableState.update {
            it.copy(
                move = MoveDraft(plan, targets, date = targets.firstOrNull { day -> day != plan.plannedOn }),
                failure = null,
                notice = null,
            )
        }
    }

    fun chooseMoveDate(date: CalendarDate) =
        mutableState.update { state ->
            val move = state.move ?: return@update state
            state.copy(move = move.copy(date = date, blocked = null))
        }

    /** The same-series unit on the chosen day, if any: shown before the server would refuse it. */
    fun checkMoveTarget(week: List<Plan>) =
        mutableState.update { state ->
            val move = state.move ?: return@update state
            val day = move.date ?: return@update state
            state.copy(move = move.copy(blocked = sameSeriesOn(day, move.plan, week)))
        }

    fun confirmMove() {
        val move = mutableState.value.move?.takeIf { !it.sending && it.blocked == null } ?: return
        val day = move.date?.takeIf { it != move.plan.plannedOn } ?: return
        mutableState.update { it.copy(move = move.copy(sending = true), failure = null) }
        viewModelScope.launch {
            when (
                val sent =
                    signedIn(deps.onUnauthorized) {
                        deps.api.movePlan(move.plan.id, day, move.plan.updatedAt)
                    }
            ) {
                is Call.Ok -> {
                    mutableState.update { it.copy(move = null, notice = R.string.plan_move_done) }
                    reload()
                }
                is Call.Err -> {
                    if (sent.failure is ApiFailure.Conflict) reload()
                    mutableState.update {
                        it.copy(move = move.copy(sending = false), failure = sent.failure)
                    }
                }
            }
        }
    }

    fun closeMove() = mutableState.update { it.copy(move = null, failure = null) }

    // Adjust the series

    fun openAdjust(
        series: List<SeriesRef>,
        capabilities: PlanEditing?,
        week: List<Plan> = emptyList(),
    ) {
        if (series.isEmpty()) return
        val weekStart = currentWeekStart()
        mutableState.update {
            it.copy(
                adjust =
                    AdjustDraft(
                        series = series,
                        canWeekScope = capabilities?.weekScope == true,
                        canPreview = capabilities?.seriesPreview == true,
                        weekStart = weekStart,
                        weekEnd = DefaultCalendarRules.addDays(weekStart, DAYS_PER_WEEK - 1),
                        week = week,
                    ),
                failure = null,
                notice = null,
            )
        }
    }

    fun chooseSeries(index: Int) =
        mutableState.update { state ->
            val adjust = state.adjust ?: return@update state
            val chosen = adjust.series.getOrNull(index) ?: return@update state
            state.copy(
                adjust = adjust.copy(chosen = index, days = chosen.days, skips = emptySet(), shown = null),
                failure = null,
            )
        }

    fun toggleAdjustDay(day: Weekday) =
        mutableState.update { state ->
            val adjust = state.adjust ?: return@update state
            state.copy(adjust = adjust.copy(days = Weekdays.toggle(adjust.days, day), shown = null))
        }

    /** A week scope needs the server's `week_scope`; without it the choice is refused, never permanent. */
    fun setAdjustScope(scope: SeriesScope) =
        mutableState.update { state ->
            val adjust = state.adjust ?: return@update state
            if (scope == SeriesScope.Week && !adjust.canWeekScope) {
                return@update state.copy(notice = R.string.plan_week_unsupported)
            }
            // Skips belong to a one-week frequency reduction only; a permanent change keeps the days.
            state.copy(adjust = adjust.copy(scope = scope, skips = emptySet(), shown = null))
        }

    /** One unit the user leaves out this week; it is skipped, not moved, and keeps its program progress. */
    fun toggleAdjustSkip(planId: String) =
        mutableState.update { state ->
            val adjust = state.adjust ?: return@update state
            val skips = if (planId in adjust.skips) adjust.skips - planId else adjust.skips + planId
            state.copy(adjust = adjust.copy(skips = skips, shown = null))
        }

    /** The week a "nur diese Woche" choice names: the current Berlin week, never a past one. */
    private fun currentWeekStart(): CalendarDate =
        DefaultCalendarRules.isoWeekStart(
            DefaultCalendarRules.berlinToday(deps.clock()),
        )

    fun previewAdjust() {
        val adjust = mutableState.value.adjust?.takeIf { !it.sending && it.days.isNotEmpty() } ?: return
        val series = adjust.current ?: return
        val request = adjustRequest(adjust, series)
        mutableState.update { it.copy(adjust = adjust.copy(sending = true), failure = null) }
        viewModelScope.launch {
            when (val sent = signedIn(deps.onUnauthorized) { deps.api.previewPlanSeries(request) }) {
                is Call.Ok ->
                    mutableState.update {
                        it.copy(adjust = adjust.copy(sending = false, shown = SeriesPreviewShown(request, sent.value)))
                    }
                is Call.Err ->
                    mutableState.update {
                        it.copy(adjust = adjust.copy(sending = false), failure = sent.failure)
                    }
            }
        }
    }

    private fun adjustRequest(
        adjust: AdjustDraft,
        series: SeriesRef,
    ): PlanSeriesPreviewRequest =
        PlanSeriesPreviewRequest(
            source =
                when (series) {
                    is SeriesRef.Program -> SeriesSource.Program(series.run.id)
                    is SeriesRef.Routine -> SeriesSource.Routine(series.template.id)
                },
            change = SeriesChange.Weekdays(adjust.days.sorted()),
            weekStart = adjust.weekStart.takeIf { adjust.scope == SeriesScope.Week },
            skipPlanIds =
                adjust.skips
                    .sorted()
                    .takeIf { adjust.scope == SeriesScope.Week }
                    .orEmpty(),
        )

    fun applyAdjust() {
        val adjust = mutableState.value.adjust ?: return
        val shown = adjust.shown?.takeIf { !adjust.sending && !it.preview.blocked } ?: return
        mutableState.update { it.copy(adjust = adjust.copy(sending = true), failure = null) }
        viewModelScope.launch {
            when (
                val sent =
                    signedIn(deps.onUnauthorized) {
                        deps.api.applyPlanSeries(PlanSeriesApplyRequest(shown.request, shown.preview.revision))
                    }
            ) {
                is Call.Ok -> {
                    mutableState.update { it.copy(adjust = null, notice = R.string.plan_adjust_done) }
                    reload()
                }
                is Call.Err -> {
                    // A stale revision or a new conflict: reload and preview again, never overwrite.
                    if (sent.failure is ApiFailure.Conflict) reload()
                    mutableState.update {
                        it.copy(adjust = adjust.copy(sending = false, shown = null), failure = sent.failure)
                    }
                }
            }
        }
    }

    /** The old route for a server without series preview: the direct program or routine patch. */
    fun saveAdjustDirect() {
        val adjust = mutableState.value.adjust?.takeIf { !it.sending && it.changed && it.days.isNotEmpty() } ?: return
        val series = adjust.current ?: return
        mutableState.update { it.copy(adjust = adjust.copy(sending = true), failure = null) }
        viewModelScope.launch {
            val sent =
                signedIn(deps.onUnauthorized) {
                    when (series) {
                        is SeriesRef.Program ->
                            deps.api.updateProgramRun(series.run.id, ProgramRunPatch.ChangeDays(adjust.days.sorted()))
                        is SeriesRef.Routine ->
                            deps.api.updateTemplate(
                                series.template.id,
                                series.template.toWrite().copy(weekdays = adjust.days.sorted()),
                            )
                    }
                }
            when (sent) {
                is Call.Ok -> {
                    mutableState.update { it.copy(adjust = null, notice = R.string.plan_adjust_done) }
                    reload()
                }
                is Call.Err ->
                    mutableState.update {
                        it.copy(adjust = adjust.copy(sending = false), failure = sent.failure)
                    }
            }
        }
    }

    /** The sheet's one button: preview first, apply the shown preview, or the direct save on an old server. */
    fun submitAdjust() {
        val adjust = mutableState.value.adjust ?: return
        when {
            !adjust.canPreview -> saveAdjustDirect()
            adjust.shown == null -> previewAdjust()
            else -> applyAdjust()
        }
    }

    fun closeAdjust() = mutableState.update { it.copy(adjust = null, failure = null) }

    // Edit one unit before it starts

    fun openUnit(
        plan: Plan,
        today: CalendarDate,
        capabilities: PlanEditing?,
    ) {
        // A started unit is protected locally as well as by the server's 409.
        if (plan.startedAt != null) return
        val scopes = editScopes(plan, today).filter { scope -> capabilities.supports(scope) }
        if (scopes.isEmpty()) return
        val draft = PlanDraft.of(PlanSource.FromStarter, plan.title, plan.exercises.map { it.asEditable() })
        mutableState.update {
            it.copy(
                unit = UnitDraft(plan, draft, scopes, weekScope = capabilities?.weekScope == true),
                failure = null,
                notice = null,
            )
        }
    }

    private fun PlanEditing?.supports(scope: EditScope): Boolean =
        when (scope) {
            EditScope.Unit -> this?.editExercises == true
            EditScope.Week -> this?.seriesPreview == true && this.weekScope
            EditScope.Routine, EditScope.ProgramPosition -> this?.seriesPreview == true
        }

    fun editUnit(change: (PlanDraft) -> PlanDraft) =
        mutableState.update { state ->
            val unit = state.unit ?: return@update state
            if (unit.sending) return@update state
            state.copy(unit = unit.copy(draft = change(unit.draft), dirty = true, shown = null))
        }

    fun addUnitExercise(exercise: Exercise) = editUnit { it.add(exercise) }

    fun chooseScope(scope: EditScope) =
        mutableState.update { state ->
            val unit = state.unit ?: return@update state
            state.copy(unit = unit.copy(scope = scope, shown = null))
        }

    /**
     * A unit-only edit patches the plan itself. A wider scope previews the series first, with
     * `week_start` for "nur diese Woche"; the apply needs the shown preview's revision.
     */
    fun saveUnit() {
        val unit = mutableState.value.unit?.takeIf { !it.sending && it.draft.exercises.isNotEmpty() } ?: return
        if (unit.scope == EditScope.Week && !unit.weekScope) {
            mutableState.update { it.copy(notice = R.string.plan_week_unsupported) }
            return
        }
        when (unit.scope) {
            EditScope.Unit -> saveUnitOnly(unit)
            else -> previewUnitSeries(unit)
        }
    }

    private fun saveUnitOnly(unit: UnitDraft) {
        mutableState.update { it.copy(unit = unit.copy(sending = true), failure = null) }
        viewModelScope.launch {
            when (
                val sent =
                    signedIn(deps.onUnauthorized) {
                        deps.api.editPlanExercises(unit.plan.id, unit.draft.exercises, unit.plan.updatedAt)
                    }
            ) {
                is Call.Ok -> {
                    mutableState.update { it.copy(unit = null, notice = R.string.plan_edit_done) }
                    reload()
                }
                is Call.Err ->
                    mutableState.update {
                        it.copy(unit = unit.copy(sending = false), failure = sent.failure)
                    }
            }
        }
    }

    private fun previewUnitSeries(unit: UnitDraft) {
        val request = unitRequest(unit) ?: return
        mutableState.update { it.copy(unit = unit.copy(sending = true), failure = null) }
        viewModelScope.launch {
            when (val sent = signedIn(deps.onUnauthorized) { deps.api.previewPlanSeries(request) }) {
                is Call.Ok ->
                    mutableState.update {
                        it.copy(unit = unit.copy(sending = false, shown = SeriesPreviewShown(request, sent.value)))
                    }
                is Call.Err ->
                    mutableState.update {
                        it.copy(unit = unit.copy(sending = false), failure = sent.failure)
                    }
            }
        }
    }

    private fun unitRequest(unit: UnitDraft): PlanSeriesPreviewRequest? {
        val source =
            when (val series = unit.plan.unitSeries()) {
                is UnitSeries.Program -> SeriesSource.Program(series.runId)
                is UnitSeries.Routine -> SeriesSource.Routine(series.templateId)
                null -> return null
            }
        return PlanSeriesPreviewRequest(
            source = source,
            change = SeriesChange.Exercises(unit.plan.id, unit.draft.exercises.map { it.asSeriesExercise() }),
            weekStart = DefaultCalendarRules.isoWeekStart(unit.plan.plannedOn).takeIf { unit.scope == EditScope.Week },
        )
    }

    fun applyUnitSeries() {
        val unit = mutableState.value.unit ?: return
        val shown = unit.shown?.takeIf { !unit.sending && !it.preview.blocked } ?: return
        mutableState.update { it.copy(unit = unit.copy(sending = true), failure = null) }
        viewModelScope.launch {
            when (
                val sent =
                    signedIn(deps.onUnauthorized) {
                        deps.api.applyPlanSeries(PlanSeriesApplyRequest(shown.request, shown.preview.revision))
                    }
            ) {
                is Call.Ok -> {
                    mutableState.update { it.copy(unit = null, notice = R.string.plan_edit_done) }
                    reload()
                }
                is Call.Err -> {
                    if (sent.failure is ApiFailure.Conflict) reload()
                    mutableState.update {
                        it.copy(unit = unit.copy(sending = false, shown = null), failure = sent.failure)
                    }
                }
            }
        }
    }

    fun closeUnit() = mutableState.update { it.copy(unit = null, failure = null) }

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    fun dismissNotice() = mutableState.update { it.copy(notice = null) }
}
