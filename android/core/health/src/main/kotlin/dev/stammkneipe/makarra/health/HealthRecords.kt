package dev.stammkneipe.makarra.health

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.HeartSample
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The exercise types Makarra writes and reads (ADR-022), in one place. */
object HealthTypes {
    const val STRENGTH = ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
    const val BIKE = ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY
    const val POOL_SWIM = ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL

    /** A swim without a pool length. */
    const val OPEN_WATER_SWIM = ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER

    /** What the import counts as a ride or a swim, whichever app wrote it. */
    val rides = setOf(ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY)
    val swims = setOf(POOL_SWIM, OPEN_WATER_SWIM)
}

/** One write: its `clientRecordId` and its window. */
data class HealthWindow(
    val clientRequestId: String,
    val start: Instant,
    val end: Instant,
) {
    /** `end` not after `start`: nothing is written. */
    val isEmpty: Boolean
        get() = !end.isAfter(start)
}

/**
 * Domain values to Health Connect records, without a client (ADR-022, PLAN.md section 9). Every record of
 * one write carries the same `clientRecordId`, so a retry with the same id upserts instead of duplicating.
 * No segments and no laps. An empty window (`end` not after `start`) writes nothing.
 */
object HealthRecords {
    /** Sessions are version 1 from the phone; version 2 is the watch's (phase 9, ADR-022). */
    const val PHONE_VERSION = 1L

    /** The app's calendar zone: performed days and the noon weigh-in are Berlin days (PLAN.md section 5). */
    val berlin: ZoneId = ZoneId.of("Europe/Berlin")

    private val noon: LocalTime = LocalTime.NOON
    private val phone = Device(type = Device.TYPE_PHONE)

    fun strength(
        window: HealthWindow,
        title: String,
        heartRate: List<HeartSample>,
        version: Long = PHONE_VERSION,
    ): List<Record> {
        val clientRequestId = window.clientRequestId
        val start = window.start
        val end = window.end
        if (window.isEmpty) return emptyList()
        val session =
            ExerciseSessionRecord(
                startTime = start,
                startZoneOffset = offset(start),
                endTime = end,
                endZoneOffset = offset(end),
                metadata = Metadata.activelyRecorded(phone, clientRequestId, version),
                exerciseType = HealthTypes.STRENGTH,
                title = title,
            )
        // Health Connect refuses a sample outside the record's window.
        val samples = heartRate.filter { !it.at.isBefore(start) && !it.at.isAfter(end) }
        val heart =
            samples.takeIf { it.isNotEmpty() }?.let {
                HeartRateRecord(
                    startTime = start,
                    startZoneOffset = offset(start),
                    endTime = end,
                    endZoneOffset = offset(end),
                    samples = it.map { sample -> HeartRateRecord.Sample(sample.at, sample.bpm.toLong()) },
                    metadata = Metadata.activelyRecorded(phone, clientRequestId, version),
                )
            }
        return listOfNotNull(session, heart)
    }

    fun bike(
        window: HealthWindow,
        distanceKm: Double?,
        kcal: Int?,
    ): List<Record> {
        if (window.isEmpty) return emptyList()
        return listOfNotNull(
            session(window, HealthTypes.BIKE),
            distanceKm?.takeIf { it > 0 }?.let { distance(window, Length.kilometers(it)) },
            kcal?.takeIf { it > 0 }?.let { calories(window, it) },
        )
    }

    fun swim(
        window: HealthWindow,
        distanceM: Int?,
        poolLengthM: Int?,
        kcal: Int?,
    ): List<Record> {
        if (window.isEmpty) return emptyList()
        val type = if (poolLengthM == null) HealthTypes.OPEN_WATER_SWIM else HealthTypes.POOL_SWIM
        return listOfNotNull(
            session(window, type),
            distanceM?.takeIf { it > 0 }?.let { distance(window, Length.meters(it.toDouble())) },
            kcal?.takeIf { it > 0 }?.let { calories(window, it) },
        )
    }

    /**
     * One weigh-in at 12:00 Europe/Berlin on [measuredOn], or at [now] when that noon is still ahead:
     * Health Connect refuses a record time in the future, so a morning weigh-in today would be lost.
     * [version] grows with every write, so an edited weigh-in replaces the earlier sample: Health Connect
     * only upserts a higher `clientRecordVersion`.
     */
    fun weight(
        clientRequestId: String,
        measuredOn: CalendarDate,
        weightKg: Double,
        version: Long,
        now: Instant,
    ): List<Record> {
        val time = minOf(noonOn(measuredOn), now)
        return listOf(
            WeightRecord(
                time = time,
                zoneOffset = offset(time),
                weight = Mass.kilograms(weightKg),
                metadata = Metadata.manualEntry(clientRequestId, version, phone),
            ),
        )
    }

    /** 12:00 Europe/Berlin on [day]. */
    fun noonOn(day: CalendarDate): Instant =
        LocalDate
            .parse(day.iso)
            .atTime(noon)
            .atZone(berlin)
            .toInstant()

    /**
     * The window of a bike or swim form, which has no start instant (PLAN.md section 9): [durationMin] long,
     * ending on [performedOn] at the Berlin time of day of [postedAt].
     */
    fun formWindow(
        performedOn: CalendarDate,
        durationMin: Int,
        postedAt: Instant,
    ): Pair<Instant, Instant> {
        val time = postedAt.atZone(berlin).toLocalTime()
        val end =
            LocalDate
                .parse(performedOn.iso)
                .atTime(time)
                .atZone(berlin)
                .toInstant()
        return end.minusSeconds(durationMin * SECONDS_PER_MINUTE) to end
    }

    private const val SECONDS_PER_MINUTE = 60L

    private fun HealthWindow.metadata() = Metadata.manualEntry(clientRequestId, PHONE_VERSION, phone)

    private fun session(
        window: HealthWindow,
        type: Int,
    ) = ExerciseSessionRecord(
        startTime = window.start,
        startZoneOffset = offset(window.start),
        endTime = window.end,
        endZoneOffset = offset(window.end),
        metadata = window.metadata(),
        exerciseType = type,
    )

    private fun distance(
        window: HealthWindow,
        length: Length,
    ) = DistanceRecord(
        startTime = window.start,
        startZoneOffset = offset(window.start),
        endTime = window.end,
        endZoneOffset = offset(window.end),
        distance = length,
        metadata = window.metadata(),
    )

    private fun calories(
        window: HealthWindow,
        kcal: Int,
    ) = ActiveCaloriesBurnedRecord(
        startTime = window.start,
        startZoneOffset = offset(window.start),
        endTime = window.end,
        endZoneOffset = offset(window.end),
        energy = Energy.kilocalories(kcal.toDouble()),
        metadata = window.metadata(),
    )
}

/** The Berlin offset at [at]; every record carries it (PLAN.md section 9). */
private fun offset(at: Instant): ZoneOffset = HealthRecords.berlin.rules.getOffset(at)
