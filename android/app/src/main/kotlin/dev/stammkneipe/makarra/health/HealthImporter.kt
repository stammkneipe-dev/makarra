package dev.stammkneipe.makarra.health

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.HealthBatch
import dev.stammkneipe.makarra.model.HealthReadFailure
import dev.stammkneipe.makarra.model.HealthSource
import dev.stammkneipe.makarra.model.ImportedRide
import dev.stammkneipe.makarra.model.ImportedSwim
import dev.stammkneipe.makarra.model.ImportedWeight
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.NewSwimSession
import dev.stammkneipe.makarra.model.healthConnectRequestId
import kotlin.math.roundToInt

/**
 * Other apps' rides, swims, and weigh-ins into Makarra (#167, ADR-022), like iOS `HealthSync`.
 *
 * Each import reads its feed from the stored changes token, posts what other apps wrote, and stores the
 * next token only after every POST or PATCH of the batch succeeded; a replayed create counts as success.
 * A failed call throws its [ApiFailure] and leaves the old token, so the next resume sends the same ids
 * again. A token the platform rejects is cleared, the last 30 days are read once, and the new token is
 * stored. Health Connect being unreadable posts nothing and keeps the token.
 *
 * [api] is the plain API: an imported record is never written back to Health Connect.
 */
class HealthImporter(
    private val source: HealthSource,
    private val api: MakarraApi,
    private val tokens: ChangesTokenStore,
) {
    suspend fun importRides() =
        run(HealthFeed.Rides, source::ridesSince) { batch ->
            batch.filterNot(ImportedRide::fromThisApp).forEach { api.createBike(bike(it)) }
        }

    suspend fun importSwims() =
        run(HealthFeed.Swims, source::swimsSince) { batch ->
            batch.filterNot(ImportedSwim::fromThisApp).forEach { api.createSwim(swim(it)) }
        }

    suspend fun importWeights() =
        run(HealthFeed.Weights, source::weightsSince) { batch ->
            latestPerDay(batch).forEach { save(it) }
        }

    private suspend fun <T> run(
        feed: HealthFeed,
        read: suspend (String?) -> HealthBatch<T>,
        post: suspend (List<T>) -> Unit,
    ) {
        val batch = batch(feed, read) ?: return
        post(batch.records)
        tokens.save(feed, batch.nextChangesToken)
    }

    private suspend fun <T> batch(
        feed: HealthFeed,
        read: suspend (String?) -> HealthBatch<T>,
    ): HealthBatch<T>? =
        try {
            read(tokens.load(feed))
        } catch (ignored: HealthReadFailure.TokenRejected) {
            // Expired or unknown: start over from the default window.
            tokens.clear(feed)
            try {
                read(null)
            } catch (ignored: HealthReadFailure) {
                // No token is stored now, so the next resume reads the window again.
                null
            }
        } catch (ignored: HealthReadFailure.Unreadable) {
            // Unavailable or not granted: nothing read, nothing posted, the token stays.
            null
        }

    /** `POST`; a 409 `measured_on_taken` with the holder's id becomes one weight-only `PATCH` of it. */
    private suspend fun save(entry: NewBodyweight) {
        try {
            api.createBodyweight(entry)
        } catch (conflict: ApiFailure.Conflict) {
            val holder =
                conflict.body.details
                    ?.takeIf { it.reason == MEASURED_ON_TAKEN }
                    ?.id ?: throw conflict
            api.updateBodyweightWeight(holder, entry.weightKg)
        }
    }

    internal companion object {
        const val MEASURED_ON_TAKEN = "measured_on_taken"
        private val MINUTES = 1..600
        private const val MAX_KM = 500.0
        private const val MAX_METERS = 100_000
        private const val MAX_KCAL = 10_000
        private const val MIN_KG = 30.0
        private const val MAX_KG = 300.0
        private val POOL_LENGTHS = setOf(25, 50)
        private const val HUNDREDTHS = 100.0
        private const val TENTHS = 10.0

        fun bike(ride: ImportedRide) =
            NewBikeSession(
                clientRequestId = healthConnectRequestId(ride.recordId),
                performedOn = ride.performedOn,
                notes = null,
                durationMin = ride.durationMin.coerceIn(MINUTES),
                distanceKm = ride.distanceKm?.takeIf { it in 0.0..MAX_KM }?.let { round(it, HUNDREDTHS) },
                kcal = ride.kcal?.takeIf { it in 0..MAX_KCAL },
            )

        fun swim(swim: ImportedSwim) =
            NewSwimSession(
                clientRequestId = healthConnectRequestId(swim.recordId),
                performedOn = swim.performedOn,
                notes = null,
                durationMin = swim.durationMin.coerceIn(MINUTES),
                distanceM = swim.distanceM?.takeIf { it in 0..MAX_METERS },
                poolLengthM = swim.poolLengthM?.takeIf { it in POOL_LENGTHS },
                kcal = swim.kcal?.takeIf { it in 0..MAX_KCAL },
            )

        /**
         * The latest reading of each Berlin day within 30…300 kg, oldest day first, rounded to 0.1 kg. A day
         * whose latest reading Makarra wrote is left out: that weigh-in is already on the server.
         */
        fun latestPerDay(weights: List<ImportedWeight>): List<NewBodyweight> =
            weights
                .filter { it.weightKg in MIN_KG..MAX_KG }
                .groupBy { it.measuredOn }
                .mapNotNull { (_, day) -> day.maxByOrNull { it.measuredAt } }
                .filterNot { it.fromThisApp }
                .sortedBy { it.measuredOn.iso }
                .map { NewBodyweight(it.measuredOn, round(it.weightKg, TENTHS), null) }

        private fun round(
            value: Double,
            steps: Double,
        ): Double = (value * steps).roundToInt() / steps
    }
}
