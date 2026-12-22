package dev.stammkneipe.makarra.model

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The export draft derives only the wire values of confirmed fields, never a missing fact. */
class StravaDraftTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun draft(
        start: LocalDateTime,
        elapsed: String = "42",
    ) = StravaExportDraft(
        performedOn = CalendarDate("2026-12-21"),
        start = start,
        elapsedMinutes = elapsed,
        zone = berlin,
    )

    @Test
    fun winterKeepsTheWallClockAndTheOffset() {
        val value = draft(LocalDateTime.of(2026, 12, 21, 18, 30))
        assertEquals("2026-12-21T18:30", value.localStart)
        assertEquals(3600, value.utcOffsetSeconds)
        assertEquals(2520, value.elapsedSeconds)
        assertEquals(StravaStartInput("2026-12-21T18:30", 3600), value.previewRequest("s1").start)
    }

    @Test
    fun summerUsesTheDaylightOffset() {
        val value =
            StravaExportDraft(
                performedOn = CalendarDate("2026-07-21"),
                start = LocalDateTime.of(2026, 7, 21, 18, 30),
                elapsedMinutes = "60",
                zone = berlin,
            )
        assertEquals(7200, value.utcOffsetSeconds)
    }

    @Test
    fun emptyOrInvalidDurationSendsNoValue() {
        val start = LocalDateTime.of(2026, 12, 21, 18, 30)
        assertNull(draft(start, "").elapsedSeconds)
        assertNull(draft(start, "-5").elapsedSeconds)
        assertNull(draft(start, "abc").elapsedSeconds)
    }

    @Test
    fun exportCarriesTheVisibilityChoice() {
        val value = draft(LocalDateTime.of(2026, 12, 21, 18, 30)).copy(visibility = StravaVisibility.OnlyMe)
        assertEquals(StravaVisibility.OnlyMe, value.exportRequest("s1").visibility)
    }
}
