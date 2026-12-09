package dev.stammkneipe.makarra.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.HeartSample
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** #166: the sink writes only granted types and never throws. */
class HealthConnectSinkTest {
    private val start = Instant.parse("2026-12-08T17:00:00Z")
    private val end = Instant.parse("2026-12-08T18:00:00Z")
    private val inserted = mutableListOf<List<Record>>()

    private fun sink(
        access: HealthAccess,
        insert: suspend (List<Record>) -> Unit = { inserted += it },
    ) = HealthConnectSink({ access }, insert) { Instant.ofEpochMilli(42) }

    private val all = HealthAccess.Granted(HealthPermissions.writable, HealthPermissions.readable)

    @Test
    fun grantedWritesTheMappedRecords() =
        runTest {
            sink(all).writeStrength("app-1", start, end, "Push", listOf(HeartSample(start.plusSeconds(5), 100)))

            val records = inserted.single()
            assertIs<ExerciseSessionRecord>(records[0])
            assertIs<HeartRateRecord>(records[1])
        }

    @Test
    fun aTypeNotGrantedIsLeftOut() =
        runTest {
            val noHeart = HealthAccess.Granted(setOf(ExerciseSessionRecord::class), emptySet())

            sink(noHeart).writeStrength("app-1", start, end, "Push", listOf(HeartSample(start.plusSeconds(5), 100)))

            assertIs<ExerciseSessionRecord>(inserted.single().single())
        }

    @Test
    fun unavailableOrNotGrantedWritesNothing() =
        runTest {
            sink(HealthAccess.Unavailable).writeBike("b", start, end, 10.0, 100)
            sink(HealthAccess.NotGranted).writeWeight("w", CalendarDate("2026-12-08"), 80.0)

            assertEquals(emptyList(), inserted)
        }

    @Test
    fun aFailingInsertDoesNotThrow() =
        runTest {
            sink(all) { throw SecurityException("revoked") }.writeSwim("s", start, end, 1000, 25, null)
            sink(all) { throw IllegalStateException("unbound") }.writeWeight("w", CalendarDate("2026-12-08"), 80.0)
        }

    @Test
    fun aWeighInIsVersionedByTheWriteTime() =
        runTest {
            sink(all).writeWeight("w", CalendarDate("2026-12-08"), 80.0)

            assertEquals(42L, assertIs<WeightRecord>(inserted.single().single()).metadata.clientRecordVersion)
        }

    @Test
    fun accessReadsTheGrantedTypes() {
        val write = HealthPermission.getWritePermission(WeightRecord::class)
        val read = HealthPermission.getReadPermission(WeightRecord::class)

        assertEquals(HealthAccess.Unavailable, HealthAccess.of(HealthConnectClient.SDK_UNAVAILABLE, setOf(write)))
        assertEquals(HealthAccess.NotGranted, HealthAccess.of(HealthConnectClient.SDK_AVAILABLE, emptySet()))
        assertEquals(
            HealthAccess.Granted(setOf(WeightRecord::class), setOf(WeightRecord::class)),
            HealthAccess.of(HealthConnectClient.SDK_AVAILABLE, setOf(write, read, "android.permission.INTERNET")),
        )
    }

    @Test
    fun thePermissionSetIsExactlyAdr022() {
        assertEquals(
            setOf(
                "android.permission.health.READ_EXERCISE",
                "android.permission.health.WRITE_EXERCISE",
                "android.permission.health.WRITE_HEART_RATE",
                "android.permission.health.WRITE_ACTIVE_CALORIES_BURNED",
                "android.permission.health.READ_DISTANCE",
                "android.permission.health.WRITE_DISTANCE",
                "android.permission.health.READ_WEIGHT",
                "android.permission.health.WRITE_WEIGHT",
            ),
            HealthPermissions.all,
        )
    }
}
