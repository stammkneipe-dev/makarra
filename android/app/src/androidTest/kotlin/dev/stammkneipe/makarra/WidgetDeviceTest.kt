package dev.stammkneipe.makarra

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.data.KeystoreTokenStore
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.TrendPoint
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.widget.GlanceWidgetRefresher
import dev.stammkneipe.makarra.widget.WidgetSnapshot
import dev.stammkneipe.makarra.widget.WidgetSnapshotStore
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** #256 on a device: publish merges week+weight into the snapshot and redraws placed widgets; clear removes it. */
class WidgetDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = WidgetSnapshotStore(context)
    private val refresher = GlanceWidgetRefresher(context)

    private suspend fun publishFixture() {
        refresher.week(
            WeeksResponse(
                target = 3,
                weeks =
                    listOf(
                        WeekStat(
                            weekStart = CalendarDate("2026-12-07"),
                            weekEnd = CalendarDate("2026-12-13"),
                            strengthSessions = 2,
                            bikeSessions = 0,
                            metTarget = false,
                        ),
                    ),
            ),
        )
        refresher.weight(
            TrendResponse(
                from = CalendarDate("2026-06-09"),
                to = CalendarDate("2026-12-13"),
                points = listOf(TrendPoint("w1", CalendarDate("2026-12-08"), 82.4, null)),
                latest = TrendPoint("w1", CalendarDate("2026-12-08"), 82.4, null),
                deltaKg = -0.3,
                windowDeltaKg = null,
                slopeKgPerWeek = null,
            ),
        )
    }

    @Test
    fun publishThenClear() =
        runBlocking {
            publishFixture()
            assertEquals(WidgetSnapshot(2, 3, 82.4, -0.3), store.read())

            refresher.clear()
            assertNull(store.read())

            // Leave the populated snapshot published so placed widgets redraw with the fixture values.
            publishFixture()
            assertEquals(WidgetSnapshot(2, 3, 82.4, -0.3), store.read())

            // A shape-valid fixture token, so a widget tap opens the (offline) shell instead of login;
            // against a dead local base URL the profile check is unreachable and the shell stays open.
            KeystoreTokenStore(context).save("ft_" + "A".repeat(43))
        }
}
