package dev.stammkneipe.makarra.wear.tile

import android.content.ComponentName
import android.net.Uri
import androidx.wear.protolayout.ActionBuilders.launchAction
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.types.LayoutString
import androidx.wear.tiles.Material3TileService
import androidx.wear.tiles.RequestBuilders.TileRequest
import androidx.wear.tiles.TileBuilders.Tile
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.Wearable
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.TilePresentation
import dev.stammkneipe.makarra.model.WatchContext
import dev.stammkneipe.makarra.model.WatchPaths
import dev.stammkneipe.makarra.model.WatchTileRules
import dev.stammkneipe.makarra.model.WatchWeek
import dev.stammkneipe.makarra.model.WatchWeekWire
import dev.stammkneipe.makarra.model.WatchWire
import dev.stammkneipe.makarra.wear.R
import dev.stammkneipe.makarra.wear.WatchActivity
import dev.stammkneipe.makarra.wear.WatchContextStore
import dev.stammkneipe.makarra.wear.awaitResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/**
 * The one Makarra tile (issue #170, ADR-021). A running workout shows its title and that it runs;
 * otherwise the current week's strength count against its target; without either, the app name
 * alone. The whole tile taps through to the watch workout activity. It only reads the phone's
 * snapshot and week data items — no API, no token, no Health Connect, no buttons, no animation.
 * Proactive refreshes go through [TileUpdateGate], at most one a minute.
 */
class MakarraTileService : Material3TileService(serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
    override suspend fun MaterialScope.tileResponse(requestParams: TileRequest): Tile {
        val presentation = loadPresentation()
        TileUpdateGate.forContext(this@MakarraTileService).recordRender()
        val texts =
            TileTexts(
                appName = getString(R.string.app_name),
                running = getString(R.string.wear_tile_running),
                weekLabel = getString(R.string.wear_tile_week_label),
            )
        val target = ComponentName(packageName, WatchActivity::class.java.name)
        val timeline =
            TimelineBuilders.Timeline.fromLayoutElement(
                tileLayout(presentation, texts, tileClick(target)),
            )
        return buildTile(timeline)
    }

    /** The current presentation from the Data Layer items, bounded; anything unreadable is no data. */
    private suspend fun loadPresentation(): TilePresentation =
        loadTilePresentation(
            readContext = { readContext() },
            readWeek = { readWeek() },
            fallbackContext = { WatchContextStore.latest },
            today = DefaultCalendarRules.berlinToday(Instant.now()),
        )

    private suspend fun readContext(): WatchContext? {
        val bytes = readItem(WatchPaths.SNAPSHOT) ?: return null
        return try {
            WatchWire.decodeContext(bytes)
        } catch (ignored: IllegalArgumentException) {
            null
        }
    }

    private suspend fun readWeek(): WatchWeek? {
        val bytes = readItem(WatchPaths.WEEK) ?: return null
        val week =
            try {
                WatchWeekWire.decode(bytes)
            } catch (ignored: IllegalArgumentException) {
                null
            }
        return week?.takeIf(WatchTileRules::isValid)
    }

    private suspend fun readItem(path: String): ByteArray? =
        try {
            val uri = Uri.parse("wear://" + path)
            val item = Wearable.getDataClient(applicationContext).getDataItem(uri).awaitResult()
            val data = item.data?.takeIf { it.isNotEmpty() }
            data?.let { DataMap.fromByteArray(it).getByteArray(WatchPaths.PAYLOAD_KEY) }
        } catch (failure: CancellationException) {
            throw failure
        } catch (ignored: ApiException) {
            null
        } catch (ignored: IllegalStateException) {
            null
        }
}

/**
 * How often the system may re-ask for the tile timeline (issue #170 review): the cached minute,
 * matching the gate. Freshness is best-effort — the system re-invokes the tile after the interval
 * (at the latest when the tile next becomes visible), and that render re-reads the newest items,
 * so a change the gate dropped inside the minute is picked up without another DataLayer event.
 */
internal const val TILE_FRESHNESS_INTERVAL_MILLIS = 60_000L

/** How long one tile render may wait on the Data Layer before it falls back to the app name. */
internal const val TILE_LOAD_TIMEOUT_MILLIS = 5_000L

/**
 * The current presentation from the newest readable data, bounded by [TILE_LOAD_TIMEOUT_MILLIS]:
 * [readContext] first, [fallbackContext] when the item is unreadable, [readWeek] beside it. A
 * timeout or unreadable item is no data, never a crash — the tile shows the app name alone.
 * Every render calls this afresh, which is what makes the freshness interval sufficient.
 */
internal suspend fun loadTilePresentation(
    readContext: suspend () -> WatchContext?,
    readWeek: suspend () -> WatchWeek?,
    fallbackContext: () -> WatchContext?,
    today: CalendarDate,
): TilePresentation =
    withTimeoutOrNull(TILE_LOAD_TIMEOUT_MILLIS) {
        val context = readContext() ?: fallbackContext()
        WatchTileRules.present(context, readWeek(), today)
    } ?: TilePresentation.AppName

/** The tile proto for one [timeline]: re-asked after the freshness minute, per [TILE_FRESHNESS_INTERVAL_MILLIS]. */
internal fun buildTile(timeline: TimelineBuilders.Timeline): Tile =
    Tile
        .Builder()
        .setFreshnessIntervalMillis(TILE_FRESHNESS_INTERVAL_MILLIS)
        .setTileTimeline(timeline)
        .build()

/** The tile's resolved strings, so the layout builder stays pure of resources. */
internal data class TileTexts(
    val appName: String,
    val running: String,
    val weekLabel: String,
)

/** The whole-tile tap: launch the watch workout activity (exported, same package). */
internal fun tileClick(target: ComponentName): ModifiersBuilders.Clickable = clickable(action = launchAction(target))

/** The tile layout for one [presentation]: text only, the whole surface clickable. */
internal fun MaterialScope.tileLayout(
    presentation: TilePresentation,
    texts: TileTexts,
    onClick: ModifiersBuilders.Clickable,
): LayoutElementBuilders.LayoutElement =
    when (presentation) {
        is TilePresentation.Workout ->
            primaryLayout(
                titleSlot = { text(presentation.title.asLayoutString()) },
                mainSlot = { text(texts.running.asLayoutString(), typography = Typography.BODY_LARGE) },
                bottomSlot = { text(texts.appName.asLayoutString()) },
                onClick = onClick,
            )
        is TilePresentation.Week ->
            primaryLayout(
                titleSlot = { text(texts.appName.asLayoutString()) },
                mainSlot = {
                    text(
                        presentation.countLabel.asLayoutString(),
                        typography = Typography.BODY_LARGE,
                    )
                },
                bottomSlot = { text(texts.weekLabel.asLayoutString()) },
                onClick = onClick,
            )
        TilePresentation.AppName ->
            primaryLayout(
                mainSlot = { text(texts.appName.asLayoutString(), typography = Typography.BODY_LARGE) },
                onClick = onClick,
            )
    }

/** A static layout string for [text]: the constructor forms apps use for plain labels. */
private fun String.asLayoutString(): LayoutString = LayoutString(this)
