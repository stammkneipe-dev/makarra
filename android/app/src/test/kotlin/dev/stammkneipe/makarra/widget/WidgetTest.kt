package dev.stammkneipe.makarra.widget

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.TrendPoint
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.ui.stats.assertKeysShip
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #171 acceptance: the snapshot file round-trips and bad data reads as null, never as a throw. */
@RunWith(RobolectricTestRunner::class)
class WidgetSnapshotStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = WidgetSnapshotStore(context)
    private val file: File
        get() = File(context.filesDir, WidgetSnapshotStore.FILE_NAME)

    @Before
    fun delete() {
        file.delete()
        File(context.filesDir, "${WidgetSnapshotStore.FILE_NAME}.tmp").delete()
    }

    @Test
    fun roundTrip() =
        runTest {
            val snapshot = WidgetSnapshot(strengthSessions = 2, target = 3, weightKg = 82.4, deltaKg = -0.3)

            store.write(snapshot)

            assertEquals(snapshot, store.read())
            assertTrue(file.isFile, file.path)
        }

    @Test
    fun roundTripWithoutWeight() =
        runTest {
            val snapshot = WidgetSnapshot(strengthSessions = 0, target = 4, weightKg = null, deltaKg = null)

            store.write(snapshot)

            assertEquals(snapshot, store.read())
        }

    @Test
    fun missingFileIsNull() =
        runTest {
            assertNull(store.read())
        }

    @Test
    fun corruptFileIsNull() =
        runTest {
            file.writeText("""{"strength_sessions":2,"target":""")

            assertNull(store.read())
        }

    @Test
    fun wrongShapeIsNull() =
        runTest {
            file.writeText("""{"strength_sessions":"two","target":3}""")

            assertNull(store.read())
        }

    @Test
    fun aNonNumericWeightIsJustMissing() =
        runTest {
            file.writeText("""{"strength_sessions":1,"target":2,"weight_kg":"heavy"}""")

            assertEquals(WidgetSnapshot(1, 2, null, null), store.read())
        }

    @Test
    fun weekStartRoundTripsAndABadStartIsMissing() =
        runTest {
            store.write(WidgetSnapshot(2, 3, null, null, "2026-12-07"))

            assertEquals(WidgetSnapshot(2, 3, null, null, "2026-12-07"), store.read())

            file.writeText("""{"strength_sessions":1,"target":2,"week_start":"monday"}""")

            assertEquals(WidgetSnapshot(1, 2, null, null), store.read())
        }
}

/** The merge into the snapshot and the package rule that keeps the token out of the widget. */
class WidgetSnapshotMappingTest {
    @Test
    fun aWeekRefreshUsesTheCurrentWeekAndKeepsTheWeight() {
        val response = WeeksResponse(target = 3, weeks = listOf(week(1), week(2)))
        val current = WidgetSnapshot(0, 0, 82.4, -0.2)

        assertEquals(WidgetSnapshot(2, 3, 82.4, -0.2, "2026-12-07"), WidgetSnapshots.week(response, current))
    }

    @Test
    fun aWeekRefreshWithoutWeeksShowsZeroOfTheTarget() {
        val response = WeeksResponse(target = 4, weeks = emptyList())

        assertEquals(WidgetSnapshot(0, 4, 80.0, null), WidgetSnapshots.week(response, WidgetSnapshot(9, 9, 80.0, null)))
    }

    @Test
    fun aWeightRefreshUsesTheLatestPointAndKeepsTheWeek() {
        val trend = trend(latest = TrendPoint("w1", CalendarDate("2026-12-08"), 82.4, null), deltaKg = -0.3)

        assertEquals(WidgetSnapshot(2, 3, 82.4, -0.3), WidgetSnapshots.weight(trend, WidgetSnapshot(2, 3, null, null)))
    }

    @Test
    fun aWeightRefreshWithoutAPointClearsTheWeight() {
        val trend = trend(latest = null, deltaKg = null)

        assertEquals(WidgetSnapshot(2, 3, null, null), WidgetSnapshots.weight(trend, WidgetSnapshot(2, 3, 82.4, -0.3)))
    }

    @Test
    fun aWeightRefreshKeepsTheWeekStart() {
        val trend = trend(latest = TrendPoint("w1", CalendarDate("2026-12-08"), 82.4, null), deltaKg = -0.3)
        val current = WidgetSnapshot(2, 3, null, null, "2026-12-07")

        assertEquals(WidgetSnapshot(2, 3, 82.4, -0.3, "2026-12-07"), WidgetSnapshots.weight(trend, current))
    }

    @Test
    fun theWidgetPackageImportsNoTokenStoreOrHttp() {
        val sources =
            File("src/main/kotlin/dev/stammkneipe/makarra/widget")
                .listFiles { it.extension == "kt" }
                .orEmpty()
        assertTrue(sources.isNotEmpty())
        sources.forEach { source ->
            val imports = source.readLines().filter { it.startsWith("import ") }
            assertEquals(emptyList(), forbiddenWidgetImports(imports), source.name)
        }
    }

    @Test
    fun theWidgetImportGuardRejectsForbiddenImports() {
        val forbidden =
            listOf(
                "import dev.stammkneipe.makarra.data.KeystoreTokenStore",
                "import dev.stammkneipe.makarra.auth.Session",
                "import androidx.datastore.core.DataStore",
                "import okhttp3.OkHttpClient",
                "import dev.stammkneipe.makarra.model.MakarraApi",
            )
        val allowed =
            allowedWidgetDatastoreImports +
                listOf(
                    "import androidx.glance.appwidget.state.updateAppWidgetState",
                    "import androidx.glance.LocalState",
                )
        assertEquals(forbidden, forbiddenWidgetImports(forbidden + allowed))
    }

    @Test
    fun everyWidgetKeyShipsInAllThreeLanguages() = assertKeysShip("widget_")

    private fun week(strength: Int) =
        WeekStat(
            weekStart = CalendarDate("2026-12-07"),
            weekEnd = CalendarDate("2026-12-13"),
            strengthSessions = strength,
            bikeSessions = 0,
            metTarget = false,
        )

    private fun trend(
        latest: TrendPoint?,
        deltaKg: Double?,
    ) = TrendResponse(
        from = CalendarDate("2026-06-09"),
        to = CalendarDate("2026-12-08"),
        points = listOfNotNull(latest),
        latest = latest,
        deltaKg = deltaKg,
        windowDeltaKg = null,
        slopeKgPerWeek = null,
    )
}

/**
 * The only DataStore imports allowed in the widget package: the exact Glance-state preference types
 * carrying the snapshot version. Any other DataStore import stays forbidden.
 */
internal val allowedWidgetDatastoreImports =
    setOf(
        "import androidx.datastore.preferences.core.Preferences",
        "import androidx.datastore.preferences.core.longPreferencesKey",
    )

/** Lowercase import markers banned in the widget package: token/auth/data stores and HTTP/API clients. */
internal val forbiddenWidgetImportMarkers =
    listOf(
        "tokenstore",
        "dev.stammkneipe.makarra.data",
        "dev.stammkneipe.makarra.auth",
        "okhttp",
        "makarraapi",
        "retrofit",
    )

/** The imports in [imports] that the widget package must never have. */
internal fun forbiddenWidgetImports(imports: List<String>): List<String> =
    imports.filter { imp ->
        val lower = imp.lowercase()
        (lower.contains("datastore") && imp !in allowedWidgetDatastoreImports) ||
            forbiddenWidgetImportMarkers.any { lower.contains(it) }
    }
