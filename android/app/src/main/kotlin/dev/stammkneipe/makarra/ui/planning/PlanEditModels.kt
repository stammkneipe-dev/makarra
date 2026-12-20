package dev.stammkneipe.makarra.ui.planning
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanExercise
import dev.stammkneipe.makarra.model.PlanSet
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateSet
import dev.stammkneipe.makarra.model.Weekday
import dev.stammkneipe.makarra.model.PlanOrigin as ApiOrigin

/**
 * Where one plan row comes from. The series matters: a one-off unit moves alone, a program or routine
 * unit keeps its series, and "Anpassen" changes the series, not the row.
 */
sealed interface UnitOrigin {
    data object Single : UnitOrigin

    data class Routine(
        val templateId: String,
    ) : UnitOrigin

    data class Program(
        val runId: String,
        val session: Int?,
    ) : UnitOrigin

    companion object {
        fun of(plan: Plan): UnitOrigin =
            when (val origin = plan.origin) {
                is ApiOrigin.Program -> Program(origin.programRunId, plan.programSession)
                is ApiOrigin.Routine -> Routine(origin.templateId)
                is ApiOrigin.Manual, null -> plan.programRunId?.let { Program(it, plan.programSession) } ?: Single
            }
    }
}

/** The series an edited unit belongs to, for the scope that reaches past the unit. */
sealed interface UnitSeries {
    data class Program(
        val runId: String,
    ) : UnitSeries

    data class Routine(
        val templateId: String,
    ) : UnitSeries
}

fun Plan.unitSeries(): UnitSeries? =
    when (val origin = origin) {
        is ApiOrigin.Program -> UnitSeries.Program(origin.programRunId)
        is ApiOrigin.Routine -> UnitSeries.Routine(origin.templateId)
        else -> programRunId?.let(UnitSeries::Program)
    }

/** True when [other] is a unit of the same series, so the two may not share a day. */
fun Plan.sameSeries(other: Plan): Boolean = programRunId != null && programRunId == other.programRunId && id != other.id

/** One series the "Anpassen" sheet can change: the running program or one routine. */
sealed interface SeriesRef {
    val title: String
    val days: Set<Weekday>

    data class Program(
        val run: ProgramRun,
    ) : SeriesRef {
        override val title: String get() = run.title
        override val days: Set<Weekday> get() = run.weekdays.filter(Weekdays::isValid).toSet()
    }

    data class Routine(
        val template: Template,
    ) : SeriesRef {
        override val title: String get() = template.title
        override val days: Set<Weekday> get() = template.weekdays.filter(Weekdays::isValid).toSet()
    }
}

/** The units of [series] in a week, for the explicit skips of a one-week frequency reduction. */
fun List<Plan>.ofSeries(series: SeriesRef): List<Plan> =
    filter { plan ->
        when (series) {
            is SeriesRef.Program -> (UnitOrigin.of(plan) as? UnitOrigin.Program)?.runId == series.run.id
            is SeriesRef.Routine -> (UnitOrigin.of(plan) as? UnitOrigin.Routine)?.templateId == series.template.id
        }
    }

/** The routines that plan on their own: weekly days, not paused. */
fun List<Template>.planningRoutines(): List<Template> = filter { it.weekdays.isNotEmpty() && !it.paused }

/**
 * What the top card of the Plan tab says: the running program and the routines that plan, or nothing.
 * [next] is the program's next session; routines have no single next unit the client knows.
 */
data class ActivePlanSummary(
    val program: ProgramRun?,
    val routines: List<Template>,
) {
    val empty: Boolean get() = program == null && routines.isEmpty()
}

/**
 * The day the "Verschieben" sheet may pick: from [today] through the end of the unit's week, so a move
 * stays inside the week the review asked for. A week already behind [today] offers no day.
 */
fun moveTargets(
    plan: Plan,
    today: CalendarDate,
): List<CalendarDate> {
    val weekStart = DefaultCalendarRules.isoWeekStart(plan.plannedOn)
    val weekEnd = DefaultCalendarRules.addDays(weekStart, DAYS_PER_WEEK - 1)
    if (today.iso > weekEnd.iso) return emptyList()
    val from = if (today.iso < weekStart.iso) weekStart else today
    return generateSequence(from) { day -> DefaultCalendarRules.addDays(day, 1) }
        .takeWhile { it.iso <= weekEnd.iso }
        .toList()
}

/** The same-series unit already on [day], so the target is blocked before the server answers. */
fun sameSeriesOn(
    day: CalendarDate,
    plan: Plan,
    week: List<Plan>,
): Plan? =
    week.firstOrNull { other ->
        other.plannedOn == day && other.status == PlanStatus.Planned && plan.sameSeries(other)
    }

/** The scope a plan edit applies to; the review's four Wirkungsbereiche. */
sealed interface EditScope {
    data object Unit : EditScope

    data object Week : EditScope

    data object Routine : EditScope

    data object ProgramPosition : EditScope
}

/**
 * What the editor offers for one unit: the whole list is always "diese Einheit"; the wider scopes only
 * where they mean something (a current week, a routine, a program position).
 */
fun editScopes(
    plan: Plan,
    today: CalendarDate,
): List<EditScope> {
    val week =
        DefaultCalendarRules.isoWeekStart(plan.plannedOn) ==
            DefaultCalendarRules.isoWeekStart(today)
    val series = plan.unitSeries()
    return buildList {
        add(EditScope.Unit)
        if (week && series != null) add(EditScope.Week)
        if (series is UnitSeries.Routine) add(EditScope.Routine)
        if (series is UnitSeries.Program) add(EditScope.ProgramPosition)
    }
}

/** A plan's exercises in the template shape the existing editor rows already edit. */
fun PlanExercise.asEditable(): TemplateExercise =
    TemplateExercise(
        id = id,
        exerciseId = exerciseId,
        exerciseName = exerciseName,
        exerciseNameDe = exerciseNameDe,
        exerciseDisplayName = exerciseDisplayName,
        exerciseMeasure = exerciseMeasure,
        position = position,
        notes = notes,
        superset = superset,
        warmupSets = warmupSets.map(PlanSet::asTemplateSet),
        sets = sets.map(PlanSet::asTemplateSet),
    )

private fun PlanSet.asTemplateSet(): TemplateSet =
    TemplateSet(
        id = id,
        setNumber = setNumber,
        reps = reps,
        weightKg = weightKg,
        restSeconds = restSeconds,
        durationS = durationS,
        distanceM = distanceM,
        level = level,
        warmup = warmup,
    )

/** One ISO week, for the day range of a move. */
private const val DAYS_PER_WEEK = 7
