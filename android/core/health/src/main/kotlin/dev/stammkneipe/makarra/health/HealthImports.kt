package dev.stammkneipe.makarra.health

import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.units.Length
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ImportedRide
import dev.stammkneipe.makarra.model.ImportedSwim
import dev.stammkneipe.makarra.model.ImportedWeight
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Health Connect records to the import shapes of `:core:model` (#167), without a client. Values are as
 * recorded; `HealthImporter` clamps them to what the API accepts. [fromThisApp] is the caller's
 * `dataOrigin.packageName` check (see [isOwn]): a record Makarra wrote is marked, so the import skips it (ADR-022).
 */
object HealthImports {
    private const val SECONDS_PER_MINUTE = 60.0

    fun ride(
        session: ExerciseSessionRecord,
        distance: Length?,
        fromThisApp: Boolean,
    ) = ImportedRide(
        recordId = session.metadata.id,
        performedOn = berlinDay(session.startTime),
        durationMin = minutes(session),
        distanceKm = distance?.inKilometers,
        // Active calories are write-only for Makarra (PLAN.md section 9), so an import has none.
        kcal = null,
        fromThisApp = fromThisApp,
    )

    fun swim(
        session: ExerciseSessionRecord,
        distance: Length?,
        fromThisApp: Boolean,
    ) = ImportedSwim(
        recordId = session.metadata.id,
        performedOn = berlinDay(session.startTime),
        durationMin = minutes(session),
        distanceM = distance?.inMeters?.roundToInt(),
        poolLengthM = poolLength(session),
        kcal = null,
        fromThisApp = fromThisApp,
    )

    fun weight(
        record: WeightRecord,
        fromThisApp: Boolean,
    ) = ImportedWeight(
        recordId = record.metadata.id,
        measuredOn = berlinDay(record.time),
        weightKg = record.weight.inKilograms,
        measuredAt = record.time,
        fromThisApp = fromThisApp,
    )

    /** True when the app with package [own] wrote [record]. */
    fun isOwn(
        record: Record,
        own: String,
    ): Boolean = record.metadata.dataOrigin.packageName == own

    /** Open water has none. A pool swim has one when every lap has the same whole-meter length. */
    fun poolLength(session: ExerciseSessionRecord): Int? {
        if (session.exerciseType == HealthTypes.OPEN_WATER_SWIM) return null
        return session.laps
            .mapNotNull { lap -> lap.length?.inMeters?.roundToInt() }
            .distinct()
            .singleOrNull()
    }

    fun berlinDay(at: Instant): CalendarDate = CalendarDate(LocalDate.ofInstant(at, HealthRecords.berlin).toString())

    private fun minutes(session: ExerciseSessionRecord): Int =
        (Duration.between(session.startTime, session.endTime).seconds / SECONDS_PER_MINUTE).roundToInt()
}
