package dev.stammkneipe.makarra.health

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.WeightRecord
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.HeartSample
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** #166: the pure mapping from domain values to Health Connect records, without a client. */
class HealthRecordsTest {
    private val start = Instant.parse("2026-12-08T17:00:00Z")
    private val end = Instant.parse("2026-12-08T18:00:00Z")

    @Test
    fun strengthWithTwoHeartSamplesIsOneSessionAndOneHeartRateRecordWithTheSameClientRecordId() {
        val heart = listOf(HeartSample(start.plusSeconds(60), 110), HeartSample(start.plusSeconds(120), 130))

        val records = HealthRecords.strength(HealthWindow("app-1", start, end), "Push", heart)

        assertEquals(2, records.size)
        val session = assertIs<ExerciseSessionRecord>(records[0])
        val rate = assertIs<HeartRateRecord>(records[1])
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, session.exerciseType)
        assertEquals("Push", session.title)
        assertEquals(start, session.startTime)
        assertEquals(end, session.endTime)
        assertEquals(listOf(110L, 130L), rate.samples.map { it.beatsPerMinute })
        records.forEach {
            assertEquals("app-1", it.metadata.clientRecordId)
            assertEquals(1L, it.metadata.clientRecordVersion)
        }
    }

    /** #169, ADR-021: a watch-recorded write carries version 2, so it replaces a platform record. */
    @Test
    fun strengthAtTheWatchVersionStampsBothRecordsWithIt() {
        val heart = listOf(HeartSample(start.plusSeconds(60), 110))

        val records = HealthRecords.strength(HealthWindow("app-1", start, end), "Push", heart, version = 2L)

        records.forEach {
            assertEquals("app-1", it.metadata.clientRecordId)
            assertEquals(2L, it.metadata.clientRecordVersion)
        }
    }

    @Test
    fun strengthWithoutHeartSamplesIsOnlyTheSession() {
        val records = HealthRecords.strength(HealthWindow("app-1", start, end), "Push", emptyList())

        assertIs<ExerciseSessionRecord>(records.single())
    }

    @Test
    fun anEmptyOrBackwardWindowWritesNothing() {
        assertEquals(emptyList(), HealthRecords.strength(HealthWindow("a", end, start), "x", emptyList()))
        assertEquals(emptyList(), HealthRecords.strength(HealthWindow("a", start, start), "x", emptyList()))
        assertEquals(emptyList(), HealthRecords.bike(HealthWindow("a", end, start), 10.0, 100))
        assertEquals(emptyList(), HealthRecords.swim(HealthWindow("a", end, start), 1000, 25, 100))
    }

    @Test
    fun bikeIsStationaryWithDistanceAndCaloriesOnlyWhenSet() {
        val full = HealthRecords.bike(HealthWindow("app-b", start, end), 20.5, 300)
        assertEquals(
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY,
            assertIs<ExerciseSessionRecord>(full[0]).exerciseType,
        )
        assertEquals(20.5, assertIs<DistanceRecord>(full[1]).distance.inKilometers, 1e-9)
        assertEquals(300.0, assertIs<ActiveCaloriesBurnedRecord>(full[2]).energy.inKilocalories, 1e-9)
        assertTrue(full.all { it.metadata.clientRecordId == "app-b" })

        assertIs<ExerciseSessionRecord>(HealthRecords.bike(HealthWindow("app-b", start, end), null, null).single())
    }

    @Test
    fun swimIsPoolWithALengthAndOpenWaterWithout() {
        val pool = HealthRecords.swim(HealthWindow("s", start, end), 1500, 25, null)
        assertEquals(HealthTypes.POOL_SWIM, assertIs<ExerciseSessionRecord>(pool[0]).exerciseType)
        assertEquals(1500.0, assertIs<DistanceRecord>(pool[1]).distance.inMeters, 1e-9)
        assertEquals(2, pool.size)

        val open = HealthRecords.swim(HealthWindow("s", start, end), null, null, 200)
        assertEquals(HealthTypes.OPEN_WATER_SWIM, assertIs<ExerciseSessionRecord>(open[0]).exerciseType)
        assertIs<ActiveCaloriesBurnedRecord>(open[1])
    }

    private fun weighIn(
        day: String,
        kg: Double,
        version: Long,
        now: Instant,
    ): WeightRecord = assertIs<WeightRecord>(HealthRecords.weight("w", CalendarDate(day), kg, version, now).single())

    @Test
    fun weightIsNoonBerlinWithTheBerlinOffset() {
        val later = Instant.parse("2027-01-01T00:00:00Z")
        val winter = weighIn("2026-12-08", 82.4, 7, later)
        assertEquals(Instant.parse("2026-12-08T11:00:00Z"), winter.time)
        assertEquals(ZoneOffset.ofHours(1), winter.zoneOffset)
        assertEquals(82.4, winter.weight.inKilograms, 1e-9)
        assertEquals("w", winter.metadata.clientRecordId)
        assertEquals(7L, winter.metadata.clientRecordVersion)

        val summer = weighIn("2026-07-01", 80.0, 1, later)
        assertEquals(Instant.parse("2026-07-01T10:00:00Z"), summer.time)
        assertEquals(ZoneOffset.ofHours(2), summer.zoneOffset)
    }

    @Test
    fun aWeighInBeforeNoonTodayIsNeverInTheFuture() {
        // Health Connect refuses a record time after now; 09:44 UTC is 10:44 in Berlin, before noon.
        val now = Instant.parse("2026-12-10T09:44:17Z")
        assertEquals(now, weighIn("2026-12-10", 81.3, 1, now).time)

        val afternoon = Instant.parse("2026-12-10T15:00:00Z")
        assertEquals(Instant.parse("2026-12-10T11:00:00Z"), weighIn("2026-12-10", 81.3, 1, afternoon).time)
    }

    @Test
    fun aFormWindowEndsOnThePerformedDayAtThePostTime() {
        val posted = Instant.parse("2026-12-08T18:30:00Z")

        val (from, to) = HealthRecords.formWindow(CalendarDate("2026-12-06"), 45, posted)

        assertEquals(Instant.parse("2026-12-06T18:30:00Z"), to)
        assertEquals(Instant.parse("2026-12-06T17:45:00Z"), from)
    }
}
