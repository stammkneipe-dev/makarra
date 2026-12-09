package dev.stammkneipe.makarra.health

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.HealthBatch
import dev.stammkneipe.makarra.model.HealthReadFailure
import dev.stammkneipe.makarra.model.HealthSource
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.ImportedRide
import dev.stammkneipe.makarra.model.ImportedSwim
import dev.stammkneipe.makarra.model.ImportedWeight
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.ui.tracking.TrackingFakeApi
import dev.stammkneipe.makarra.ui.tracking.bike
import dev.stammkneipe.makarra.ui.tracking.conflict
import dev.stammkneipe.makarra.ui.tracking.offline
import dev.stammkneipe.makarra.ui.tracking.weighIn
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class MemoryChangesTokens : ChangesTokenStore {
    val tokens = mutableMapOf<HealthFeed, String>()

    override suspend fun load(feed: HealthFeed): String? = tokens[feed]

    override suspend fun save(
        feed: HealthFeed,
        token: String,
    ) {
        tokens[feed] = token
    }

    override suspend fun clear(feed: HealthFeed) {
        tokens.remove(feed)
    }
}

/** Answers each read from a queue; a queued `null` throws [HealthReadFailure.TokenRejected]. */
class FakeHealthSource : HealthSource {
    val asked = mutableListOf<String?>()
    val rides = ArrayDeque<HealthBatch<ImportedRide>?>()
    val swims = ArrayDeque<HealthBatch<ImportedSwim>?>()
    val weights = ArrayDeque<HealthBatch<ImportedWeight>?>()
    var unreadable = false

    private fun <T> next(
        token: String?,
        queue: ArrayDeque<HealthBatch<T>?>,
    ): HealthBatch<T> {
        asked += token
        if (unreadable) throw HealthReadFailure.Unreadable(SecurityException("denied"))
        return queue.removeFirst() ?: throw HealthReadFailure.TokenRejected()
    }

    override suspend fun ridesSince(changesToken: String?) = next(changesToken, rides)

    override suspend fun swimsSince(changesToken: String?) = next(changesToken, swims)

    override suspend fun weightsSince(changesToken: String?) = next(changesToken, weights)
}

/** #167 acceptance with fakes: own-origin skip, token rules, 409 → one PATCH, clamps. */
class HealthImporterTest {
    private val api = TrackingFakeApi()
    private val source = FakeHealthSource()
    private val tokens = MemoryChangesTokens()
    private val importer = HealthImporter(source, api, tokens)
    private val day = CalendarDate("2026-12-08")

    private fun ride(
        id: String,
        own: Boolean = false,
        minutes: Int = 45,
        km: Double? = 20.0,
    ) = ImportedRide(id, day, minutes, km, null, own)

    private fun weight(
        id: String,
        kg: Double,
        at: String,
        own: Boolean = false,
        on: String = "2026-12-08",
    ) = ImportedWeight(id, CalendarDate(on), kg, Instant.parse(at), own)

    @Test
    fun aRecordFromMakarraIsNotPosted() =
        runTest {
            source.rides += HealthBatch(listOf(ride("Own-1", own = true), ride("ABC")), "t1")

            importer.importRides()

            assertEquals(listOf("hc-abc"), api.bikes.map { it.clientRequestId })
            assertEquals("t1", tokens.tokens[HealthFeed.Rides])
        }

    @Test
    fun aFailedPostLeavesTheStoredTokenUnchanged() =
        runTest {
            tokens.tokens[HealthFeed.Rides] = "t0"
            source.rides += HealthBatch(listOf(ride("a"), ride("b")), "t1")
            api.bikeReply = { if (it.clientRequestId == "hc-b") throw offline() else Idempotent(bike("x"), false) }

            assertFailsWith<ApiFailure.Network> { importer.importRides() }

            assertEquals("t0", tokens.tokens[HealthFeed.Rides])
            assertEquals(listOf<String?>("t0"), source.asked)
        }

    @Test
    fun aReplayIsSuccessAndAdvances() =
        runTest {
            tokens.tokens[HealthFeed.Rides] = "t0"
            source.rides += HealthBatch(listOf(ride("a")), "t1")
            api.bikeReply = { Idempotent(bike("x"), replayed = true) }

            importer.importRides()

            assertEquals("t1", tokens.tokens[HealthFeed.Rides])
        }

    @Test
    fun anEmptyBatchPostsNothingAndStoresTheNextToken() =
        runTest {
            tokens.tokens[HealthFeed.Swims] = "t0"
            source.swims += HealthBatch(emptyList(), "t1")

            importer.importSwims()

            assertEquals(emptyList(), api.calls)
            assertEquals("t1", tokens.tokens[HealthFeed.Swims])
        }

    @Test
    fun aRejectedTokenIsClearedThenOneWindowReadStoresTheNewToken() =
        runTest {
            tokens.tokens[HealthFeed.Rides] = "stale"
            source.rides += null
            source.rides += HealthBatch(listOf(ride("a")), "fresh")

            importer.importRides()

            assertEquals(listOf<String?>("stale", null), source.asked)
            assertEquals(1, api.bikes.size)
            assertEquals("fresh", tokens.tokens[HealthFeed.Rides])
        }

    @Test
    fun unreadableHealthConnectPostsNothingAndKeepsTheToken() =
        runTest {
            tokens.tokens[HealthFeed.Weights] = "t0"
            source.unreadable = true

            importer.importWeights()

            assertEquals(emptyList(), api.calls)
            assertEquals("t0", tokens.tokens[HealthFeed.Weights])
        }

    @Test
    fun weight409BecomesOnePatchOfTheHolder() =
        runTest {
            source.weights += HealthBatch(listOf(weight("w", 81.46, "2026-12-08T07:00:00Z")), "t1")
            api.createReply = { throw conflict("measured_on_taken", "w-old") }
            val patched = mutableListOf<Pair<String, Double>>()
            val patching =
                object : MakarraApi by api {
                    override suspend fun updateBodyweightWeight(
                        id: String,
                        weightKg: Double,
                    ) = weighIn(id, "2026-12-08", weightKg).also { patched += id to weightKg }
                }

            HealthImporter(source, patching, tokens).importWeights()

            assertEquals(listOf("createBodyweight"), api.calls)
            assertEquals(listOf("w-old" to 81.5), patched)
            assertEquals("t1", tokens.tokens[HealthFeed.Weights])
        }

    @Test
    fun aConflictWithoutAnIdFailsAndKeepsTheToken() =
        runTest {
            source.weights += HealthBatch(listOf(weight("w", 80.0, "2026-12-08T07:00:00Z")), "t1")
            api.createReply = { throw conflict("measured_on_taken", null) }

            assertFailsWith<ApiFailure.Conflict> { importer.importWeights() }

            assertNull(tokens.tokens[HealthFeed.Weights])
        }

    @Test
    fun weightIsTheLatestReadingPerBerlinDayWithinRangeAndSkipsDaysWhoseLatestIsOurs() {
        val entries =
            HealthImporter.latestPerDay(
                listOf(
                    weight("a", 82.0, "2026-12-08T06:00:00Z"),
                    weight("b", 81.04, "2026-12-08T20:00:00Z"),
                    weight("c", 500.0, "2026-12-08T21:00:00Z"),
                    weight("d", 80.0, "2026-12-07T06:00:00Z", on = "2026-12-07"),
                    weight("e", 79.0, "2026-12-07T08:00:00Z", own = true, on = "2026-12-07"),
                    weight("f", 29.0, "2026-12-06T08:00:00Z", on = "2026-12-06"),
                ),
            )

        assertEquals(listOf(NewBodyweight(day, 81.0, null)), entries)
    }

    @Test
    fun bikeMinutesAreClampedAndTheIdIsHcLowercase() {
        assertEquals(1, HealthImporter.bike(ride("X", minutes = 0)).durationMin)
        assertEquals(600, HealthImporter.bike(ride("X", minutes = 900)).durationMin)
        assertEquals("hc-x", HealthImporter.bike(ride("X")).clientRequestId)
        assertNull(HealthImporter.bike(ride("X", km = 900.0)).distanceKm)
    }

    @Test
    fun swimPoolLengthIsOnly25Or50() {
        fun swim(pool: Int?) = ImportedSwim("s", day, 30, 1000, pool, null)
        assertEquals(25, HealthImporter.swim(swim(25)).poolLengthM)
        assertEquals(50, HealthImporter.swim(swim(50)).poolLengthM)
        assertNull(HealthImporter.swim(swim(33)).poolLengthM)
        assertNull(HealthImporter.swim(swim(null)).poolLengthM)
        assertEquals(600, HealthImporter.swim(ImportedSwim("s", day, 700, null, null, null)).durationMin)
    }

    @Test
    fun ownSwimsAreSkipped() =
        runTest {
            source.swims += HealthBatch(listOf(ImportedSwim("s", day, 30, 1000, 25, null, fromThisApp = true)), "t1")

            importer.importSwims()

            assertEquals(emptyList(), api.swims)
        }
}
