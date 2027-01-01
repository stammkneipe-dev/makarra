package dev.stammkneipe.makarra.ui.stats

import dev.stammkneipe.makarra.model.TrainingDay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

private const val DAYS_IN_WEEK = 7

/** One day cell of the training calendar. Rest days are level 0. */
internal data class HeatDay(
    val date: LocalDate,
    val level: Int,
    val sessions: Int,
    val strength: Boolean,
    val bike: Boolean,
    val swim: Boolean,
)

/** One Monday-first column; a null entry is a day outside the window. */
internal data class HeatWeek(
    val weekStart: LocalDate,
    val days: List<HeatDay?>,
)

/** A month header above the calendar: the column it starts in and its short name. */
internal data class HeatMonth(
    val week: Int,
    val name: String,
)

internal fun TrainingDay.date(): LocalDate = LocalDate.parse(performedOn.iso)

/**
 * The window as calendar columns, Monday first, oldest left. A day without training is a level-0
 * cell, so the grid is a real calendar and not only the trained days.
 */
internal fun heatWeeks(
    days: List<TrainingDay>,
    from: LocalDate,
    to: LocalDate,
): List<HeatWeek> {
    val byDate = days.associateBy { it.date() }
    val weeks = mutableListOf<HeatWeek>()
    var start = from.with(DayOfWeek.MONDAY)
    while (!start.isAfter(to)) {
        val column =
            (0 until DAYS_IN_WEEK).map { offset ->
                val date = start.plusDays(offset.toLong())
                when {
                    date.isBefore(from) || date.isAfter(to) -> null
                    else -> {
                        val day = byDate[date]
                        HeatDay(
                            date = date,
                            level = day?.level ?: 0,
                            sessions = day?.sessions ?: 0,
                            strength = (day?.strengthSessions ?: 0) > 0,
                            bike = (day?.bikeSessions ?: 0) > 0,
                            swim = (day?.swimSessions ?: 0) > 0,
                        )
                    }
                }
            }
        weeks += HeatWeek(start, column)
        start = start.plusWeeks(1)
    }
    return weeks
}

/** Column index and name where a month first appears. */
internal fun heatMonths(
    weeks: List<HeatWeek>,
    locale: Locale,
): List<HeatMonth> {
    var lastMonth = 0
    val marks = mutableListOf<HeatMonth>()
    weeks.forEachIndexed { index, week ->
        val first = week.days.filterNotNull().firstOrNull() ?: return@forEachIndexed
        if (first.date.monthValue == lastMonth) return@forEachIndexed
        lastMonth = first.date.monthValue
        marks += HeatMonth(index, first.date.month.getDisplayName(TextStyle.SHORT, locale))
    }
    return marks
}

/** Pixel ranges run from the logical start in both LTR and RTL. Never draw a partial month name. */
internal fun heatLabelStart(
    month: IntRange,
    viewport: IntRange,
    labelWidth: Int,
): Int? {
    val start = maxOf(month.first, viewport.first)
    val end = minOf(month.last, viewport.last)
    return start.takeIf { end - start + 1 >= labelWidth }
}

/** The month's numbers on the recap card, all from its training days. */
internal data class MonthlyRecap(
    val month: YearMonth,
    val sessions: Int,
    val strength: Int,
    val bike: Int,
    val swim: Int,
    val activeDays: Int,
    val minutes: Int,
    val longestStreak: Int,
) {
    fun title(locale: Locale): String = month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale) + " " + month.year

    fun heatWeeks(days: List<TrainingDay>): List<HeatWeek> = heatWeeks(days, month.atDay(1), month.atEndOfMonth())

    companion object {
        fun from(
            days: List<TrainingDay>,
            month: YearMonth,
        ): MonthlyRecap {
            val inMonth = days.filter { YearMonth.from(it.date()) == month }
            return MonthlyRecap(
                month = month,
                sessions = inMonth.sumOf { it.sessions },
                strength = inMonth.sumOf { it.strengthSessions },
                bike = inMonth.sumOf { it.bikeSessions },
                swim = inMonth.sumOf { it.swimSessions },
                activeDays = inMonth.size,
                minutes = inMonth.sumOf { it.minutes },
                longestStreak = longestStreak(days, month),
            )
        }
    }
}

/** The longest run of consecutive training days inside the month, ignoring the rest of the year. */
internal fun longestStreak(
    days: List<TrainingDay>,
    month: YearMonth,
): Int {
    val dates = days.map { it.date() }.filter { YearMonth.from(it) == month }.sorted()
    var longest = 0
    var run = 0
    var previous: LocalDate? = null
    for (date in dates) {
        run = if (previous != null && previous.plusDays(1) == date) run + 1 else 1
        longest = maxOf(longest, run)
        previous = date
    }
    return longest
}
