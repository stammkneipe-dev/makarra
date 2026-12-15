package dev.stammkneipe.makarra.model

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The tile contract of issue #170, pure: presentation, week mapping, the one-minute throttle. */
class WatchTileTest {
    private val at: Instant = Instant.parse("2026-12-14T18:10:00Z")

    private fun workoutContext(title: String = "Push") =
        WatchContext.Workout(
            WatchSnapshot(
                title = title,
                next = null,
                restEndsAt = null,
                setsDone = 1,
                setsTotal = 4,
                clientRequestId = "app-1",
                recorder = HealthRecorder.Watch,
                steps = emptyList(),
                applied = emptyList(),
                stopwatch = null,
                heartRateBpm = null,
                ended = null,
            ),
        )

    private fun weekStat(sessions: Int) =
        WeekStat(
            weekStart = CalendarDate("2026-12-14"),
            weekEnd = CalendarDate("2026-12-20"),
            strengthSessions = sessions,
            bikeSessions = 0,
            metTarget = sessions >= 3,
        )

    @Test
    fun aWorkoutSnapshotWinsOverTheWeek() {
        assertEquals(
            TilePresentation.Workout("Push"),
            present(workoutContext(), WatchWeek(2, 3)),
        )
    }

    @Test
    fun idleWithAWeekShowsTheWeekCount() {
        assertEquals(TilePresentation.Week(2, 3), present(WatchContext.Idle, WatchWeek(2, 3)))
        assertEquals(TilePresentation.Week(2, 3), present(null, WatchWeek(2, 3)))
        assertEquals(
            TilePresentation.Week(0, 3),
            present(WatchContext.Ended(WatchEnding.Saved(at)), WatchWeek(0, 3)),
        )
        assertEquals("2/3", TilePresentation.Week(2, 3).countLabel)
    }

    @Test
    fun missingOrInvalidWeekShowsOnlyTheAppName() {
        assertEquals(TilePresentation.AppName, present(WatchContext.Idle, null))
        assertEquals(TilePresentation.AppName, present(null, null))
        assertEquals(TilePresentation.AppName, present(WatchContext.Idle, WatchWeek(2, 0)))
        assertEquals(TilePresentation.AppName, present(WatchContext.Idle, WatchWeek(-1, 3)))
        // Fifteen is beyond the server's target range: not a week this phone could have sent.
        assertEquals(TilePresentation.AppName, present(WatchContext.Idle, WatchWeek(2, 15)))
    }

    @Test
    fun lastMondayShowsZeroOnThisMondayAndSundayKeepsTheCount() {
        val lastMonday = CalendarDate("2026-12-07")
        val sunday = CalendarDate("2026-12-13")
        val thisMonday = CalendarDate("2026-12-14")
        val week = WatchWeek(2, 3, lastMonday)

        assertEquals(2, WeekDisplay.displayedSessions(2, lastMonday, sunday))
        assertEquals(0, WeekDisplay.displayedSessions(2, lastMonday, thisMonday))
        assertEquals(TilePresentation.Week(0, 3), present(WatchContext.Idle, week, thisMonday))
        assertEquals("0/3", TilePresentation.Week(0, 3).countLabel)
    }

    @Test
    fun theSameMondayKeepsTheCount() {
        val monday = CalendarDate("2026-12-14")
        val wednesday = CalendarDate("2026-12-16")

        assertEquals(2, WeekDisplay.displayedSessions(2, monday, wednesday))
        assertEquals(TilePresentation.Week(2, 3), present(null, WatchWeek(2, 3, monday), wednesday))
    }

    @Test
    fun aMissingOrUnreadableStartKeepsTheCount() {
        val today = CalendarDate("2026-12-16")

        assertEquals(2, WeekDisplay.displayedSessions(2, null, today))
        assertEquals(2, WeekDisplay.displayedSessions(2, CalendarDate("not-a-date"), today))
        assertEquals(TilePresentation.Week(2, 3), present(WatchContext.Idle, WatchWeek(2, 3), today))
    }

    @Test
    fun weekFromTakesTheLastWeekTheServerSent() {
        val response = WeeksResponse(target = 3, weeks = listOf(weekStat(1), weekStat(2)))
        assertEquals(WatchWeek(2, 3, CalendarDate("2026-12-14")), WatchTileRules.weekFrom(response))
        assertNull(WatchTileRules.weekFrom(WeeksResponse(target = 3, weeks = emptyList())))
    }

    @Test
    fun weekWireRoundTrips() {
        val week = WatchWeek(strengthSessions = 2, target = 3, weekStart = CalendarDate("2026-12-14"))
        assertEquals(week, WatchWeekWire.decode(WatchWeekWire.encode(week)))
        assertEquals(WatchWeek(2, 3), WatchWeekWire.decode(WatchWeekWire.encode(WatchWeek(2, 3))))
        // A payload from before weekStart existed still decodes; the tile keeps that count.
        val legacy = """{"strengthSessions":2,"target":3}""".encodeToByteArray()
        assertEquals(WatchWeek(2, 3), WatchWeekWire.decode(legacy))
        // An unknown key from a newer peer is ignored, like every other Data Layer item.
        val newer = """{"strengthSessions":2,"target":3,"extra":1}""".encodeToByteArray()
        assertEquals(WatchWeek(2, 3), WatchWeekWire.decode(newer))
        assertEquals("/makarra/week", WatchPaths.WEEK)
    }

    private fun present(
        context: WatchContext?,
        week: WatchWeek?,
        today: CalendarDate = CalendarDate("2026-12-14"),
    ): TilePresentation = WatchTileRules.present(context, week, today)

    @Test
    fun firstUpdateIsDueAndInsideOneMinuteIsNot() {
        assertTrue(TileUpdateThrottle.due(null, null, nowWallMillis = 1_000L, nowElapsedMillis = 5_000L))
        assertFalse(
            TileUpdateThrottle.due(
                lastWallMillis = 1_000L,
                lastElapsedMillis = 5_000L,
                nowWallMillis = 60_999L,
                nowElapsedMillis = 64_999L,
            ),
        )
    }

    @Test
    fun exactlyOneMinuteIsDue() {
        assertTrue(
            TileUpdateThrottle.due(
                lastWallMillis = 1_000L,
                lastElapsedMillis = 5_000L,
                nowWallMillis = 61_000L,
                nowElapsedMillis = 5_000L,
            ),
        )
        assertTrue(
            TileUpdateThrottle.due(
                lastWallMillis = 1_000L,
                lastElapsedMillis = 5_000L,
                nowWallMillis = 1_000L,
                nowElapsedMillis = 65_000L,
            ),
        )
    }

    @Test
    fun aBackwardsWallClockStillUpdatesByElapsedTime() {
        // The wall clock jumped back an hour (manual change, bad NTP fix): elapsed still advances.
        assertTrue(
            TileUpdateThrottle.due(
                lastWallMillis = 3_600_000L,
                lastElapsedMillis = 10_000L,
                nowWallMillis = 0L,
                nowElapsedMillis = 70_000L,
            ),
        )
    }

    @Test
    fun afterARebootTheWallClockCarriesTheUpdate() {
        // Elapsed reset to near zero at reboot; the persisted wall instant still proves the minute.
        assertTrue(
            TileUpdateThrottle.due(
                lastWallMillis = 1_000L,
                lastElapsedMillis = 900_000L,
                nowWallMillis = 121_000L,
                nowElapsedMillis = 2_000L,
            ),
        )
        // Both clocks behind the last update (reboot inside the same minute, clock unset): not due.
        assertFalse(
            TileUpdateThrottle.due(
                lastWallMillis = 1_000L,
                lastElapsedMillis = 900_000L,
                nowWallMillis = 500L,
                nowElapsedMillis = 2_000L,
            ),
        )
    }
}
