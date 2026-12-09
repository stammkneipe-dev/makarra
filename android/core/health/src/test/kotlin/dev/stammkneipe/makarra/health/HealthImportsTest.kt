package dev.stammkneipe.makarra.health

import androidx.health.connect.client.records.ExerciseLap
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import dev.stammkneipe.makarra.model.CalendarDate
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #167: Health Connect records to the import shapes, without a client. */
class HealthImportsTest {
    private val start = Instant.parse("2026-12-07T23:30:00Z")
    private val end = Instant.parse("2026-12-08T00:15:00Z")

    // The data origin is set by Health Connect on read and cannot be built in a test; isOwn is a one-liner.
    private fun metadata(id: String) = Metadata.manualEntryWithId(id)

    private fun session(
        type: Int,
        laps: List<ExerciseLap> = emptyList(),
    ) = ExerciseSessionRecord(
        startTime = start,
        startZoneOffset = ZoneOffset.UTC,
        endTime = end,
        endZoneOffset = ZoneOffset.UTC,
        metadata = metadata("REC-1"),
        exerciseType = type,
        laps = laps,
    )

    private fun lap(
        from: Long,
        meters: Double,
    ) = ExerciseLap(start.plusSeconds(from), start.plusSeconds(from + 60), Length.meters(meters))

    @Test
    fun aRideIsTheBerlinDayOfItsStartWithMinutesAndDistance() {
        val record = session(ExerciseSessionRecord.EXERCISE_TYPE_BIKING)
        val ride = HealthImports.ride(record, Length.kilometers(12.5), false)

        assertEquals("REC-1", ride.recordId)
        // 23:30 UTC is 00:30 in Berlin the next day.
        assertEquals(CalendarDate("2026-12-08"), ride.performedOn)
        assertEquals(45, ride.durationMin)
        assertEquals(12.5, ride.distanceKm)
        assertFalse(ride.fromThisApp)
    }

    @Test
    fun aRecordFromThisAppIsMarked() {
        val ride = HealthImports.ride(session(HealthTypes.BIKE), null, true)

        assertTrue(ride.fromThisApp)
        assertNull(ride.distanceKm)
        // A record built here has an empty origin, so it is not ours.
        assertFalse(HealthImports.isOwn(session(HealthTypes.BIKE), "dev.stammkneipe.makarra"))
    }

    @Test
    fun aPoolLengthNeedsLapsOfOneLength() {
        val even = session(HealthTypes.POOL_SWIM, laps = listOf(lap(0, 25.0), lap(120, 25.2)))
        val mixed = session(HealthTypes.POOL_SWIM, laps = listOf(lap(0, 25.0), lap(120, 50.0)))
        val open = session(HealthTypes.OPEN_WATER_SWIM, laps = listOf(lap(0, 25.0)))

        assertEquals(25, HealthImports.swim(even, Length.meters(1000.4), false).poolLengthM)
        assertEquals(1000, HealthImports.swim(even, Length.meters(1000.4), false).distanceM)
        assertNull(HealthImports.poolLength(mixed))
        assertNull(HealthImports.poolLength(open))
    }

    @Test
    fun aWeightKeepsItsInstantForTheLatestPerDay() {
        val at = Instant.parse("2026-12-08T06:00:00Z")
        val record = WeightRecord(at, ZoneOffset.UTC, Mass.kilograms(81.2), metadata("W-1"))

        val weight = HealthImports.weight(record, true)

        assertEquals(CalendarDate("2026-12-08"), weight.measuredOn)
        assertEquals(at, weight.measuredAt)
        assertEquals(81.2, weight.weightKg, 1e-9)
        assertTrue(weight.fromThisApp)
    }
}
