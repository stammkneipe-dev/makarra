package dev.stammkneipe.makarra.wear.tile

import android.content.ComponentName
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.material3.materialScope
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.TilePresentation
import dev.stammkneipe.makarra.model.WatchContext
import dev.stammkneipe.makarra.model.WatchSnapshot
import dev.stammkneipe.makarra.model.WatchWeek
import dev.stammkneipe.makarra.wear.WatchActivity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** Issue #170 acceptance at the click: the whole tile launches the watch workout activity. */
@RunWith(RobolectricTestRunner::class)
class MakarraTileServiceTest {
    @Test
    fun tileClickLaunchesTheWatchActivity() {
        val target = ComponentName("dev.stammkneipe.makarra", WatchActivity::class.java.name)

        val launch = assertIs<ActionBuilders.LaunchAction>(tileClick(target).onClick)
        val activity = assertNotNull(launch.androidActivity)

        assertEquals("dev.stammkneipe.makarra", activity.packageName)
        assertEquals(WatchActivity::class.java.name, activity.className)
    }

    /**
     * Review #263: the tile timeline re-asks after the gated minute, so a change the gate dropped
     * inside the minute is re-read on the next render instead of waiting an hour.
     */
    @Test
    fun builtTileFreshnessIsTheGatedMinute() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val deviceParameters = DeviceParametersBuilders.DeviceParameters.Builder().build()
        val target = ComponentName("dev.stammkneipe.makarra", WatchActivity::class.java.name)
        val texts = TileTexts(appName = "Makarra", running = "läuft", weekLabel = "Kraft diese Woche")

        val timeline =
            androidx.wear.protolayout.TimelineBuilders.Timeline.fromLayoutElement(
                materialScope(context, deviceParameters) {
                    tileLayout(TilePresentation.Workout("Push"), texts, tileClick(target))
                },
            )
        val tile = buildTile(timeline)

        assertEquals(TILE_FRESHNESS_INTERVAL_MILLIS, tile.freshnessIntervalMillis)
        assertEquals(60_000L, TILE_FRESHNESS_INTERVAL_MILLIS)
    }

    /**
     * Review #263: a re-render after the freshness minute fetches the newest state with no new
     * Data Layer event — the terminal change (workout gone, week current) shows on the next load.
     */
    @Test
    fun reloadAfterFreshnessShowsTheLatestStateWithoutADataEvent() =
        runTest {
            var context: WatchContext? =
                WatchContext.Workout(
                    WatchSnapshot(
                        title = "Push",
                        next = null,
                        restEndsAt = null,
                        setsDone = 4,
                        setsTotal = 4,
                        clientRequestId = "app-1",
                        recorder = HealthRecorder.Watch,
                        steps = emptyList(),
                        applied = emptyList(),
                        stopwatch = null,
                        heartRateBpm = null,
                        ended = null,
                    ),
                )
            var week: WatchWeek? = WatchWeek(strengthSessions = 2, target = 3)

            suspend fun load(): TilePresentation =
                loadTilePresentation(
                    readContext = { context },
                    readWeek = { week },
                    fallbackContext = { null },
                    today = CalendarDate("2026-12-14"),
                )

            assertEquals(TilePresentation.Workout("Push"), load())
            // The terminal change lands (no listener, no gate request): the next render reads it.
            context = WatchContext.Idle
            assertEquals(TilePresentation.Week(2, 3), load())
            week = null
            assertEquals(TilePresentation.AppName, load())
        }
}
