package dev.stammkneipe.makarra.health

import android.os.RemoteException
import androidx.health.connect.client.records.Record
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.HealthSink
import dev.stammkneipe.makarra.model.HeartSample
import java.io.IOException
import java.time.Instant

/**
 * [HealthSink] over Health Connect (#166, ADR-022). Callers write only after the server stored the
 * session or weigh-in. Records of a type the user did not grant are left out; Health Connect being
 * unavailable, denied, or failing drops the write. This never throws, so a save never fails because of it.
 *
 * [access] is read per write, since the user can revoke a type at any time. [insert] is
 * `HealthConnectClient.insertRecords`, which upserts by `clientRecordId`. [clock] versions weigh-ins.
 */
class HealthConnectSink(
    private val access: suspend () -> HealthAccess,
    private val insert: suspend (List<Record>) -> Unit,
    private val clock: () -> Instant,
) : HealthSink {
    override suspend fun writeStrength(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        title: String,
        heartRate: List<HeartSample>,
    ) = write(HealthRecords.strength(HealthWindow(clientRequestId, start, end), title, heartRate))

    /** The watch's version (ADR-021) replaces any record the watch platform inserted for this id. */
    override suspend fun writeStrength(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        title: String,
        heartRate: List<HeartSample>,
        version: Long,
    ) = write(HealthRecords.strength(HealthWindow(clientRequestId, start, end), title, heartRate, version))

    override suspend fun writeBike(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        distanceKm: Double?,
        kcal: Int?,
    ) = write(HealthRecords.bike(HealthWindow(clientRequestId, start, end), distanceKm, kcal))

    override suspend fun writeSwim(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        distanceM: Int?,
        poolLengthM: Int?,
        kcal: Int?,
    ) = write(HealthRecords.swim(HealthWindow(clientRequestId, start, end), distanceM, poolLengthM, kcal))

    /** The write time is the version, so an edited weigh-in of the same day replaces the earlier sample. */
    override suspend fun writeWeight(
        clientRequestId: String,
        measuredOn: CalendarDate,
        weightKg: Double,
    ) {
        val now = clock()
        write(HealthRecords.weight(clientRequestId, measuredOn, weightKg, now.toEpochMilli(), now))
    }

    private suspend fun write(records: List<Record>) {
        if (records.isEmpty()) return
        try {
            val granted = access()
            val allowed = records.filter { granted.canWrite(it::class) }
            if (allowed.isNotEmpty()) insert(allowed)
        } catch (ignored: SecurityException) {
            // Revoked between the access read and the insert.
        } catch (ignored: IllegalStateException) {
            // The Health Connect service is not reachable or the request was refused.
        } catch (ignored: IllegalArgumentException) {
            // A record Health Connect refuses; the session itself is stored on the server.
        } catch (ignored: IOException) {
            // Disk trouble on the Health Connect side.
        } catch (ignored: RemoteException) {
            // The Health Connect process failed.
        }
    }
}

/** No Health Connect: writes nothing. The default where a caller has no sink, such as tests. */
object NoHealthSink : HealthSink {
    override suspend fun writeStrength(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        title: String,
        heartRate: List<HeartSample>,
    ) = Unit

    override suspend fun writeBike(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        distanceKm: Double?,
        kcal: Int?,
    ) = Unit

    override suspend fun writeSwim(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        distanceM: Int?,
        poolLengthM: Int?,
        kcal: Int?,
    ) = Unit

    override suspend fun writeWeight(
        clientRequestId: String,
        measuredOn: CalendarDate,
        weightKg: Double,
    ) = Unit
}
