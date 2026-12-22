package dev.stammkneipe.makarra.ui.tracking

import dev.stammkneipe.makarra.model.BikeSession
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.SwimSession
import org.junit.Test
import kotlin.test.assertEquals

/** The duration field starts with what the session already knows, never with an invented value. */
class StravaDefaultsTest {
    private val day = CalendarDate("2026-12-21")
    private val stamp = "2026-12-21T18:00:00Z"

    @Test
    fun aRidePrefillsItsRecordedMinutes() {
        val ride =
            Session.Bike(
                BikeSession(
                    id = "b1",
                    performedOn = day,
                    notes = null,
                    durationMin = 45,
                    createdAt = stamp,
                    updatedAt = stamp,
                ),
            )
        assertEquals("45", defaultMinutes(ride))
    }

    @Test
    fun aSwimPrefillsItsRecordedMinutes() {
        val swim =
            Session.Swim(
                SwimSession(
                    id = "w1",
                    performedOn = day,
                    notes = null,
                    durationMin = 38,
                    distanceM = null,
                    poolLengthM = null,
                    kcal = null,
                    createdAt = stamp,
                    updatedAt = stamp,
                ),
            )
        assertEquals("38", defaultMinutes(swim))
    }

    @Test
    fun strengthHasNoRecordedDuration() {
        val strength =
            Session.Strength(
                StrengthSession(
                    id = "s1",
                    performedOn = day,
                    notes = null,
                    exercises = emptyList(),
                    createdAt = stamp,
                    updatedAt = stamp,
                ),
            )
        assertEquals("", defaultMinutes(strength))
    }
}
