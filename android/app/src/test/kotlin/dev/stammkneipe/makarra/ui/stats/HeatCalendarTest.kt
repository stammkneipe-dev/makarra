package dev.stammkneipe.makarra.ui.stats

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.TrainingDay
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pure calendar behind the heatmap and the recap card, no Android classes. */
class HeatCalendarTest {
    private fun day(
        date: String,
        sessions: Int = 1,
        strength: Int = 1,
        bike: Int = 0,
        minutes: Int = 0,
    ) = TrainingDay(
        performedOn = CalendarDate(date),
        sessions = sessions,
        strengthSessions = strength,
        bikeSessions = bike,
        swimSessions = 0,
        minutes = minutes,
        distanceM = 0,
        level = minOf(4, sessions),
    )

    @Test
    fun fillsTheCalendarWithRestDays() {
        val weeks = heatWeeks(listOf(day("2026-12-02")), LocalDate.parse("2026-11-30"), LocalDate.parse("2026-12-06"))

        assertEquals(1, weeks.size)
        assertEquals(
            listOf("2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06"),
            weeks[0].days.map { it?.date?.toString() },
        )
        assertEquals(1, weeks[0].days[2]?.sessions)
        assertEquals(0, weeks[0].days[0]?.level)
    }

    @Test
    fun padsTheFirstAndLastWeekToMondayAndSunday() {
        val weeks = heatWeeks(emptyList(), LocalDate.parse("2026-12-02"), LocalDate.parse("2026-12-08"))

        assertEquals(2, weeks.size)
        assertEquals(null, weeks[0].days[0])
        assertEquals("2026-12-02", weeks[0].days[2]?.date?.toString())
        assertEquals("2026-12-07", weeks[1].days[0]?.date?.toString())
        assertEquals("2026-12-08", weeks[1].days[1]?.date?.toString())
        assertEquals(null, weeks[1].days[2])
    }

    @Test
    fun marksEachMonthWhereItStarts() {
        val weeks = heatWeeks(emptyList(), LocalDate.parse("2026-11-30"), LocalDate.parse("2026-12-13"))
        val de = Locale.GERMAN
        val marks = heatMonths(weeks, de)
        val expected =
            listOf(11, 12).map {
                LocalDate.of(2000, it, 1).month.getDisplayName(TextStyle.SHORT, de)
            }

        assertEquals(listOf(0, 1), marks.map { it.week })
        assertEquals(expected, marks.map { it.name })
    }

    @Test
    fun keepsOnlyWholeMonthLabelsInsideTheVisibleColumns() {
        val july = 100 until 200
        assertEquals(100, heatLabelStart(july, 0 until 300, 40))
        assertEquals(105, heatLabelStart(july, 105 until 300, 40))
        assertEquals(160, heatLabelStart(july, 160 until 300, 40))
        assertEquals(null, heatLabelStart(july, 161 until 300, 40))
        assertEquals(null, heatLabelStart(july, 0 until 139, 40))
        assertEquals(null, heatLabelStart(july, 0 until 300, 101))
    }

    @Test
    fun countsTheMonthAndItsLongestStreak() {
        val days =
            listOf(
                day("2026-12-01"),
                day("2026-12-02"),
                day("2026-12-04", sessions = 2, strength = 0, bike = 2, minutes = 60),
                day("2026-11-30"),
            )
        val recap = MonthlyRecap.from(days, YearMonth.of(2026, 12))

        assertEquals(4, recap.sessions)
        assertEquals(3, recap.activeDays)
        assertEquals(2, recap.strength)
        assertEquals(2, recap.bike)
        assertEquals(60, recap.minutes)
        assertEquals(2, recap.longestStreak)
        assertEquals(31, recap.heatWeeks(days).sumOf { week -> week.days.count { it != null } })
        assertTrue(recap.title(Locale.GERMAN).startsWith("Dezember"))
        assertTrue(recap.title(Locale.GERMAN).endsWith("2026"))
    }

    @Test
    fun anEmptyMonthIsAllZeros() {
        val recap = MonthlyRecap.from(emptyList(), YearMonth.of(2026, 12))

        assertEquals(0, recap.sessions)
        assertEquals(0, recap.activeDays)
        assertEquals(0, recap.longestStreak)
    }
}
