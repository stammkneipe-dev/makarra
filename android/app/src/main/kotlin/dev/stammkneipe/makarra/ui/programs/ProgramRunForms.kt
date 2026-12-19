package dev.stammkneipe.makarra.ui.programs

import dev.stammkneipe.makarra.model.ProgramEquipment
import dev.stammkneipe.makarra.model.ProgramLiftResult
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.RepeatProgramRun
import dev.stammkneipe.makarra.model.StartWeight
import dev.stammkneipe.makarra.model.Weekday
import dev.stammkneipe.makarra.ui.planning.Weekdays
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/**
 * "Tage ändern" and the days of "Wiederholen", like iOS `ProgramDaysRows`: no fixed days, or exactly
 * [sessionsPerWeek] of them. The API takes any count; the app keeps the week readable.
 */
data class ProgramDaysForm(
    val sessionsPerWeek: Int,
    val fixed: Boolean,
    val days: Set<Weekday>,
) {
    val valid: Boolean
        get() = !fixed || days.size == sessionsPerWeek

    /** What the server stores: the sorted days, or none without fixed days. */
    val chosen: List<Weekday>
        get() = if (fixed) days.sorted() else emptyList()

    fun toggle(day: Weekday): ProgramDaysForm = copy(days = Weekdays.toggle(days, day))

    companion object {
        fun of(run: ProgramRun): ProgramDaysForm =
            ProgramDaysForm(
                run.sessionsPerWeek,
                fixed = run.weekdays.isNotEmpty(),
                days = run.weekdays.filter(Weekdays::isValid).toSet(),
            )
    }
}

/**
 * "Wiederholen" of a finished run (iOS `ProgramStartDraft(repeating:)`): the run's days and growing weights,
 * and its end weights as editable start weights. [requestId] is made once, so a retry replays.
 */
data class RepeatForm(
    val runId: String,
    val title: String,
    val days: ProgramDaysForm,
    val progressive: Boolean,
    val weights: List<WeightField>,
    val requestId: String,
) {
    val canStart: Boolean
        get() = days.valid && weights.none { it.input == StartWeightInput.Bad }

    fun body(): RepeatProgramRun? =
        if (!canStart) {
            null
        } else {
            RepeatProgramRun(
                clientRequestId = requestId,
                repeatOf = runId,
                weekdays = days.chosen,
                progressive = progressive,
                replace = false,
                startWeights =
                    weights.mapNotNull { field ->
                        (field.input as? StartWeightInput.Kg)?.let { StartWeight(field.exerciseId, it.value) }
                    },
            )
        }

    companion object {
        fun of(
            run: ProgramRun,
            requestId: String,
            locale: Locale,
        ): RepeatForm =
            RepeatForm(
                runId = run.id,
                title = run.title,
                days = ProgramDaysForm.of(run),
                progressive = run.progressive,
                weights =
                    run.exercises
                        .filter { it.main && it.durationS == null }
                        .distinctBy { it.exerciseId }
                        .map { exercise ->
                            WeightField(
                                exercise.exerciseId,
                                exercise.exerciseDisplayName,
                                exercise.weightKg?.let { ProgramNumbers.number(it, locale) }.orEmpty(),
                            )
                        },
                requestId = requestId,
            )
    }
}

/** The run's week, iOS `ProgramRun.currentWeek`: the next session's week, or the last week once done. */
val ProgramRun.currentWeek: Int
    get() = next?.week ?: weeks

/** The session number the progress line shows, iOS `ProgramRunCard.progressLine`. */
val ProgramRun.shownSession: Int
    get() = minOf(next?.number ?: sessionsDone, sessionsTotal)

/** Numbers of the program texts in the device locale, like iOS `ProgramFormat`. */
object ProgramNumbers {
    private const val MAX_FRACTION = 2
    private const val KG_PER_TONNE = 1_000.0

    /** "62,5", "60": up to two decimals, no grouping. */
    fun number(
        value: Double,
        locale: Locale,
    ): String =
        NumberFormat
            .getNumberInstance(locale)
            .apply {
                maximumFractionDigits = MAX_FRACTION
                minimumFractionDigits = 0
                isGroupingUsed = false
            }.format(value)

    /** Tonnes with one decimal, half away from zero, never negative: iOS `ShareStats.moved` without " t". */
    fun tonnes(
        kg: Double,
        locale: Locale,
    ): String =
        NumberFormat
            .getNumberInstance(locale)
            .apply {
                maximumFractionDigits = 1
                minimumFractionDigits = 1
                roundingMode = RoundingMode.HALF_UP
            }.format(maxOf(0.0, kg) / KG_PER_TONNE)

    /** "60 → 97,5 kg (+37,5 kg)"; without a start weight the last weight; without a last weight nothing. */
    fun lift(
        lift: ProgramLiftResult,
        locale: Locale,
    ): String? =
        lift.lastLiftedKg?.let { last ->
            val start = lift.startWeightKg
            if (start == null) {
                "${number(last, locale)} kg"
            } else {
                val gained = lift.gainedKg ?: (last - start)
                val sign = if (gained < 0) "−" else "+"
                "${number(start, locale)} → ${number(last, locale)} kg ($sign${number(abs(gained), locale)} kg)"
            }
        }
}

/** Dumbbell programs state their weights per dumbbell. */
val ProgramEquipment?.perDumbbell: Boolean
    get() = this == ProgramEquipment.Dumbbells
