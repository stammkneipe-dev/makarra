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
        return Tile
            .Builder()
            .setFreshnessIntervalMillis(FRESHNESS_INTERVAL_MILLIS)
            .setTileTimeline(
                TimelineBuilders.Timeline.fromLayoutElement(
                    tileLayout(presentation, texts, tileClick(target)),
                ),
            ).build()
    }

    /** The current presentation from the Data Layer items, bounded; anything unreadable is no data. */
    private suspend fun loadPresentation(): TilePresentation =
        withTimeoutOrNull(LOAD_TIMEOUT_MILLIS) {
            val context = readContext() ?: WatchContextStore.latest
            WatchTileRules.present(context, readWeek())
        } ?: TilePresentation.AppName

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

    private companion object {
        /** The system may re-ask for the tile after an hour; data changes ask sooner, gated. */
        const val FRESHNESS_INTERVAL_MILLIS = 60 * 60 * 1000L
        const val LOAD_TIMEOUT_MILLIS = 5_000L
    }
}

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
                        "${presentation.strengthSessions}/${presentation.target}".asLayoutString(),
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
