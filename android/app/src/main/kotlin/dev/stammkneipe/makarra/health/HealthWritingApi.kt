package dev.stammkneipe.makarra.health

import dev.stammkneipe.makarra.model.BikeSession
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.HealthSink
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.NewSwimSession
import dev.stammkneipe.makarra.model.SwimSession
import java.time.Instant

/**
 * #166: the API of the bike, swim, and weight screens. A create or update the server answered, a replay
 * included, then goes to [health]; a failed call throws before that, so nothing half-saved reaches Health
 * Connect. The sink never throws, so the save never fails because of it.
 *
 * Only the tracking screens get this. The outbox flusher and [HealthImporter] use the plain API: a queued
 * write has no form window any more, and an imported ride must not be written back.
 */
class HealthWritingApi(
    private val api: MakarraApi,
    private val health: HealthSink,
    private val clock: () -> Instant,
) : MakarraApi by api {
    override suspend fun createBike(body: NewBikeSession): Idempotent<BikeSession> =
        api.createBike(body).also {
            val (start, end) = HealthRecords.formWindow(body.performedOn, body.durationMin, clock())
            health.writeBike(body.clientRequestId, start, end, body.distanceKm, body.kcal)
        }

    override suspend fun createSwim(body: NewSwimSession): Idempotent<SwimSession> =
        api.createSwim(body).also {
            val (start, end) = HealthRecords.formWindow(body.performedOn, body.durationMin, clock())
            health.writeSwim(body.clientRequestId, start, end, body.distanceM, body.poolLengthM, body.kcal)
        }

    /** The row id is the `clientRecordId`, so a later edit or a 409 PATCH of the same row replaces the sample. */
    override suspend fun createBodyweight(body: NewBodyweight): Bodyweight {
        val row = api.createBodyweight(body)
        write(row)
        return row
    }

    override suspend fun updateBodyweight(
        id: String,
        body: NewBodyweight,
    ): Bodyweight = api.updateBodyweight(id, body).also { write(it) }

    private suspend fun write(row: Bodyweight) = health.writeWeight(row.id, row.measuredOn, row.weightKg)
}
