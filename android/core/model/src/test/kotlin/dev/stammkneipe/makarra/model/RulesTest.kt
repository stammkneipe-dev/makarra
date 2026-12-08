package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun d(iso: String) = CalendarDate(iso)

private fun input(
    reps: Int? = null,
    weightKg: Double? = null,
    durationS: Int? = null,
    distanceM: Int? = null,
    level: Int? = null,
) = SetInput(reps, weightKg, durationS, distanceM, level)

class CalendarRulesTest {
    private val rules = DefaultCalendarRules

    @Test
    fun berlinTodayIsAheadOfUtcAtNewYear() {
        assertEquals(d("2026-01-01"), rules.berlinToday(Instant.parse("2025-12-31T23:30:00Z")))
    }

    @Test
    fun berlinTodayUsesTheSummerOffset() {
        assertEquals(d("2026-07-01"), rules.berlinToday(Instant.parse("2026-06-30T22:30:00Z")))
    }

    @Test
    fun weekCrossesTheYearBoundary() {
        assertEquals(d("2025-12-29"), rules.isoWeekStart(d("2026-01-01")))
        assertEquals(d("2026-01-04"), rules.isoWeekEnd(d("2026-01-01")))
    }

    @Test
    fun januarySundayEndsTheDecemberWeek() {
        assertEquals(d("2022-12-26"), rules.isoWeekStart(d("2023-01-01")))
        assertEquals(d("2023-01-01"), rules.isoWeekEnd(d("2023-01-01")))
    }

    @Test
    fun mondayIsItsOwnWeekStart() {
        assertEquals(d("2026-01-05"), rules.isoWeekStart(d("2026-01-05")))
    }

    @Test
    fun weekdayOneIsMonday() {
        assertEquals(1, rules.isoWeekday(d("2026-01-05")))
        assertEquals(7, rules.isoWeekday(d("2026-01-04")))
    }

    @Test
    fun addDaysCrossesMonthAndYear() {
        assertEquals(d("2026-01-04"), rules.addDays(d("2025-12-28"), 7))
        assertEquals(d("2026-02-28"), rules.addDays(d("2026-03-01"), -1))
    }

    @Test
    fun parseAcceptsARealDate() {
        assertEquals(d("2024-02-29"), rules.parseCalendarDate("2024-02-29"))
    }

    @Test
    fun parseRejectsImpossibleDates() {
        listOf("2026-13-01", "2026-02-31", "2025-02-29", "2026-1-01", "not a date", "").forEach {
            assertFailsWith<IllegalArgumentException>(it) { rules.parseCalendarDate(it) }
        }
    }

    @Test
    fun otherFunctionsRejectAnInvalidDate() {
        assertFailsWith<IllegalArgumentException> { rules.isoWeekStart(d("2026-02-31")) }
        assertFailsWith<IllegalArgumentException> { rules.addDays(d("2026-13-01"), 1) }
    }
}

class SetRulesTest {
    private val rules = DefaultSetRules

    @Test
    fun setKindFollowsKindAndMeasure() {
        assertNull(rules.setKindOf(ExerciseKind.Bike, ExerciseMeasure.Reps))
        assertEquals(SetKind.Cardio, rules.setKindOf(ExerciseKind.Cardio, ExerciseMeasure.Time))
        assertEquals(SetKind.Time, rules.setKindOf(ExerciseKind.Strength, ExerciseMeasure.Time))
        assertEquals(SetKind.Strength, rules.setKindOf(ExerciseKind.Strength, ExerciseMeasure.Reps))
    }

    @Test
    fun strengthWarmupKeepsItsRole() {
        assertEquals(
            Checked.Ok(LoggedSet(10, 0.0, null, null, null, warmup = true)),
            rules.checkLoggedSet(SetKind.Strength, input(reps = 10, weightKg = 0.0), warmup = true),
        )
    }

    @Test
    fun cardioCannotBeAWarmup() {
        val result = rules.checkLoggedSet(SetKind.Cardio, input(durationS = 60), warmup = true)
        val issue = assertIs<Checked.Fail>(result).issue
        assertEquals("warmup", issue.path)
        assertTrue(issue.message.startsWith("A cardio set cannot be a warm-up"))
    }

    @Test
    fun cardioIsOneRepAtZeroKg() {
        assertEquals(
            Checked.Ok(LoggedSet(1, 0.0, 600, 2000, 5, warmup = false)),
            rules.checkLoggedSet(SetKind.Cardio, input(durationS = 600, distanceM = 2000, level = 5), warmup = false),
        )
    }

    @Test
    fun cardioNeedsADurationAndNoWeight() {
        assertEquals(
            Checked.Fail(SetIssue("duration_s", "Required on a cardio exercise.")),
            rules.checkLoggedSet(SetKind.Cardio, input(distanceM = 100), warmup = false),
        )
        assertEquals(
            Checked.Fail(SetIssue("weight_kg", "A cardio set has weight_kg 0.")),
            rules.checkLoggedSet(SetKind.Cardio, input(durationS = 60, weightKg = 5.0), warmup = false),
        )
    }

    @Test
    fun strengthRefusesIntervalFields() {
        assertEquals(
            Checked.Fail(SetIssue("distance_m", "Not allowed on a strength exercise.")),
            rules.checkLoggedSet(SetKind.Strength, input(reps = 5, weightKg = 50.0, distanceM = 10), warmup = false),
        )
    }

    @Test
    fun strengthNeedsRepsAndWeight() {
        assertEquals(
            Checked.Fail(SetIssue("reps", "Required on a strength exercise.")),
            rules.checkLoggedSet(SetKind.Strength, input(weightKg = 50.0), warmup = false),
        )
        assertEquals(
            Checked.Fail(SetIssue("weight_kg", "Required on a strength exercise.")),
            rules.checkLoggedSet(SetKind.Strength, input(reps = 5), warmup = false),
        )
    }

    @Test
    fun oldAppPlankRepsBecomeSeconds() {
        assertEquals(
            Checked.Ok(LoggedSet(1, 0.0, 45, null, null, warmup = false)),
            rules.checkLoggedSet(SetKind.Time, input(reps = 45), warmup = false),
        )
        assertEquals(
            Checked.Ok(LoggedSet(1, 0.0, 30, null, null, warmup = false)),
            rules.checkLoggedSet(SetKind.Time, input(reps = 1), warmup = false),
        )
    }

    @Test
    fun timeSetKeepsAnOptionalWeight() {
        assertEquals(
            Checked.Ok(LoggedSet(1, 10.0, 60, null, null, warmup = false)),
            rules.checkLoggedSet(SetKind.Time, input(durationS = 60, weightKg = 10.0), warmup = false),
        )
    }

    @Test
    fun timeSetRefusesRepsAboveOneAndCardioFields() {
        assertEquals(
            Checked.Fail(SetIssue("reps", "A time set has reps 1.")),
            rules.checkLoggedSet(SetKind.Time, input(durationS = 60, reps = 3), warmup = false),
        )
        assertEquals(
            Checked.Fail(SetIssue("level", "Not allowed on a time exercise.")),
            rules.checkLoggedSet(SetKind.Time, input(durationS = 60, level = 2), warmup = false),
        )
    }
}

class SupersetRulesTest {
    private val rules = DefaultSupersetRules

    private fun g(vararg numbers: Int?) = numbers.map { SupersetEntry(it, SetKind.Strength) }

    @Test
    fun maxMembersIsFour() {
        assertEquals(4, rules.maxMembers)
    }

    @Test
    fun findsAdjacentRunsAndSkipsARunOfOne() {
        assertEquals(listOf(listOf(0, 1), listOf(3, 4, 5)), rules.runs(g(1, 1, null, 2, 2, 2, 3)))
    }

    @Test
    fun equalNumbersApartAreSeparateRuns() {
        assertEquals(listOf(listOf(0, 1), listOf(3, 4)), rules.runs(g(1, 1, null, 1, 1)))
        assertEquals(emptyList(), rules.runs(g(1, null, 1)))
    }

    @Test
    fun cardioWithANumberIsAnIssueEvenAlone() {
        val entries = g(1) + SupersetEntry(1, SetKind.Cardio)
        assertEquals(SetIssue("exercises.1.superset", "Only strength exercises form a superset."), rules.issue(entries))
        assertEquals(
            SetIssue("exercises.0.superset", "Only strength exercises form a superset."),
            rules.issue(listOf(SupersetEntry(7, SetKind.Cardio))),
        )
    }

    @Test
    fun fifthAdjacentMemberIsRefused() {
        assertNull(rules.issue(g(1, 1, 1, 1)))
        assertEquals(
            SetIssue("exercises.5.superset", "A superset has at most 4 exercises."),
            rules.issue(g(null, 1, 1, 1, 1, 1)),
        )
    }

    @Test
    fun cardioWithoutANumberNextToAGroupIsFine() {
        assertNull(rules.issue(g(1, 1) + SupersetEntry(null, SetKind.Cardio)))
    }
}

class WarmupRulesTest {
    private val rules = DefaultWarmupRules

    private fun steps(vararg pairs: Pair<Int, Double>) = pairs.map { (reps, kg) -> WarmupStep(reps, kg) }

    @Test
    fun constantsMatchIos() {
        assertEquals(20.0, rules.barKg)
        assertEquals(2.5, rules.stepKg)
        assertEquals(60, rules.restSeconds)
    }

    @Test
    fun hundredKiloRamp() {
        assertEquals(steps(10 to 20.0, 5 to 50.0, 3 to 70.0, 1 to 85.0), rules.ramp(100.0))
    }

    @Test
    fun iosVectors() {
        assertEquals(steps(10 to 20.0, 5 to 30.0, 3 to 42.5, 1 to 50.0), rules.ramp(60.0))
        assertEquals(steps(10 to 20.0, 5 to 30.0, 3 to 42.5, 1 to 52.5), rules.ramp(61.25))
        assertEquals(steps(10 to 20.0, 1 to 25.0), rules.ramp(30.0))
        assertEquals(steps(10 to 20.0), rules.ramp(22.5))
    }

    @Test
    fun nothingAtOrBelowTheBarOrWithoutAWeight() {
        assertEquals(emptyList(), rules.ramp(20.0))
        assertEquals(emptyList(), rules.ramp(15.0))
        assertEquals(emptyList(), rules.ramp(null))
    }

    @Test
    fun alwaysClimbsAndNeverReachesTheWorkWeight() {
        generateSequence(20.5) { it + 0.5 }.takeWhile { it <= 300.0 }.forEach { work ->
            val weights = rules.ramp(work).map { it.weightKg }
            assertEquals(weights.sorted().distinct(), weights, "climbs at $work")
            assertTrue(weights.all { it >= rules.barKg && it < work }, "between bar and $work")
        }
    }
}

class TierRulesTest {
    private val rules = DefaultTierRules

    @Test
    fun everyTierCoversNone() {
        Tier.entries.forEach { assertTrue(rules.covers(it, Tier.None)) }
    }

    @Test
    fun noneNeverCoversAPaidTier() {
        listOf(Tier.Plus, Tier.Premium, Tier.Vip).forEach { assertFalse(rules.covers(Tier.None, it)) }
    }

    @Test
    fun higherTiersIncludeLowerOnes() {
        assertTrue(rules.covers(Tier.Vip, Tier.Premium))
        assertTrue(rules.covers(Tier.Premium, Tier.Plus))
        assertTrue(rules.covers(Tier.Plus, Tier.Plus))
        assertFalse(rules.covers(Tier.Plus, Tier.Premium))
        assertFalse(rules.covers(Tier.Premium, Tier.Vip))
    }
}

class SwimRulesTest {
    private val rules = DefaultSwimRules

    @Test
    fun paceIsMinutesPerHundredMeters() {
        assertEquals("2:00", rules.pace(30, 1500))
        assertEquals("2:05", rules.pace(25, 1200))
        assertEquals("0:06", rules.pace(1, 1000))
    }

    @Test
    fun noPaceWithoutAPositiveDistance() {
        assertNull(rules.pace(40, null))
        assertNull(rules.pace(40, 0))
        assertNull(rules.pace(40, -5))
    }
}
