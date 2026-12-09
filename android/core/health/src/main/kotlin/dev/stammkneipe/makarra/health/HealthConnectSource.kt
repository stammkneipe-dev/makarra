package dev.stammkneipe.makarra.health

import android.os.RemoteException
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Length
import dev.stammkneipe.makarra.model.HealthBatch
import dev.stammkneipe.makarra.model.HealthReadFailure
import dev.stammkneipe.makarra.model.HealthSource
import dev.stammkneipe.makarra.model.ImportedRide
import dev.stammkneipe.makarra.model.ImportedSwim
import dev.stammkneipe.makarra.model.ImportedWeight
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlin.reflect.KClass

/**
 * [HealthSource] over Health Connect with changes tokens (#167, ADR-022), read in the foreground only.
 *
 * Without a token: a new token first, then the last [WINDOW] of records, so nothing written in between is
 * lost. With a token: every page of changes; deletions are ignored. An expired token is
 * [HealthReadFailure.TokenRejected]; anything else Health Connect throws is [HealthReadFailure.Unreadable].
 * Rides and swims each keep their own token over exercise sessions, as the docs recommend per consumer.
 * Records Makarra wrote come back marked `fromThisApp`; the importer skips them.
 */
class HealthConnectSource(
    private val health: HealthConnect,
    private val clock: () -> Instant,
) : HealthSource {
    override suspend fun ridesSince(changesToken: String?): HealthBatch<ImportedRide> =
        sessions(changesToken, HealthTypes.rides) { client, session ->
            HealthImports.ride(session, distanceOf(client, session), mine(session))
        }

    override suspend fun swimsSince(changesToken: String?): HealthBatch<ImportedSwim> =
        sessions(changesToken, HealthTypes.swims) { client, session ->
            HealthImports.swim(session, distanceOf(client, session), mine(session))
        }

    override suspend fun weightsSince(changesToken: String?): HealthBatch<ImportedWeight> =
        read(WeightRecord::class, changesToken) { _, records ->
            records.filterIsInstance<WeightRecord>().map { HealthImports.weight(it, mine(it)) }
        }

    private fun mine(record: Record) = HealthImports.isOwn(record, health.ownPackage)

    private suspend fun <T> sessions(
        changesToken: String?,
        types: Set<Int>,
        map: suspend (HealthConnectClient, ExerciseSessionRecord) -> T,
    ): HealthBatch<T> =
        read(ExerciseSessionRecord::class, changesToken) { client, records ->
            records
                .filterIsInstance<ExerciseSessionRecord>()
                .filter { it.exerciseType in types }
                .map { map(client, it) }
        }

    private suspend fun <T> read(
        type: KClass<out Record>,
        changesToken: String?,
        map: suspend (HealthConnectClient, List<Record>) -> List<T>,
    ): HealthBatch<T> {
        val client = health.clientOrNull() ?: throw HealthReadFailure.Unreadable(IllegalStateException("unavailable"))
        return guarded {
            val (records, next) =
                if (changesToken == null) window(client, type) else changes(client, changesToken)
            HealthBatch(map(client, records), next)
        }
    }

    /** What Health Connect throws for a read becomes [HealthReadFailure.Unreadable]; a rejected token passes. */
    private suspend fun <T> guarded(block: suspend () -> T): T {
        val failure: Exception =
            try {
                return block()
            } catch (denied: SecurityException) {
                denied
            } catch (unbound: IllegalStateException) {
                unbound
            } catch (disk: IOException) {
                disk
            } catch (remote: RemoteException) {
                remote
            }
        throw HealthReadFailure.Unreadable(failure)
    }

    /** The token comes first: a record written while the window is read shows up in the next changes. */
    private suspend fun window(
        client: HealthConnectClient,
        type: KClass<out Record>,
    ): Pair<List<Record>, String> {
        val token = client.getChangesToken(ChangesTokenRequest(setOf(type)))
        val now = clock()
        val range = TimeRangeFilter.between(now.minus(WINDOW), now)
        val records = mutableListOf<Record>()
        var page: String? = null
        do {
            val response = client.readRecords(ReadRecordsRequest(type, range, pageToken = page))
            records += response.records
            // The docs: an empty string, not only null, can mean the last page.
            page = response.pageToken?.takeIf { it.isNotEmpty() }
        } while (page != null)
        return records to token
    }

    private suspend fun changes(
        client: HealthConnectClient,
        token: String,
    ): Pair<List<Record>, String> {
        val records = mutableListOf<Record>()
        var next = token
        do {
            val response =
                try {
                    client.getChanges(next)
                } catch (ignored: IllegalArgumentException) {
                    // A token the platform does not know, such as one from before a reinstall.
                    throw HealthReadFailure.TokenRejected()
                }
            if (response.changesTokenExpired) throw HealthReadFailure.TokenRejected()
            records += response.changes.filterIsInstance<UpsertionChange>().map { it.record }
            next = response.nextChangesToken
        } while (response.hasMore)
        return records to next
    }

    /** The distance the same app recorded over the session; null without distance access or data. */
    private suspend fun distanceOf(
        client: HealthConnectClient,
        session: ExerciseSessionRecord,
    ): Length? =
        try {
            client
                .aggregate(
                    AggregateRequest(
                        metrics = setOf(DistanceRecord.DISTANCE_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(session.startTime, session.endTime),
                        dataOriginFilter = setOf(session.metadata.dataOrigin),
                    ),
                )[DistanceRecord.DISTANCE_TOTAL]
        } catch (ignored: SecurityException) {
            // READ_DISTANCE not granted: the session imports without a distance.
            null
        }

    private companion object {
        /** The default read window, like the iOS lookback (ADR-022). No history permission. */
        val WINDOW: Duration = Duration.ofDays(30)
    }
}
