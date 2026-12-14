package dev.stammkneipe.makarra.wear

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.WearableListenerService
import dev.stammkneipe.makarra.model.WatchPaths
import dev.stammkneipe.makarra.model.WatchTileRules
import dev.stammkneipe.makarra.model.WatchWeekWire
import dev.stammkneipe.makarra.wear.tile.TileUpdateGate

/**
 * The watch's receive path for the phone's tile week (issue #170). A valid `/makarra/week` write
 * asks for a tile update through the one-minute gate; the tile itself re-reads the data item when
 * the system renders it. Invalid payloads ask for nothing. Declared in the manifest for
 * `DATA_CHANGED` on [WatchPaths.WEEK], like the snapshot listener.
 */
class WatchWeekListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val valid =
            events
                .filter { it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path == WatchPaths.WEEK }
                .mapNotNull { event ->
                    event.dataItem.data
                        ?.let { DataMap.fromByteArray(it) }
                        ?.getByteArray(WatchPaths.PAYLOAD_KEY)
                }.any { bytes ->
                    val week =
                        try {
                            WatchWeekWire.decode(bytes)
                        } catch (ignored: IllegalArgumentException) {
                            null
                        }
                    week != null && WatchTileRules.isValid(week)
                }
        if (valid) TileUpdateGate.requestIfDue(this)
    }
}
