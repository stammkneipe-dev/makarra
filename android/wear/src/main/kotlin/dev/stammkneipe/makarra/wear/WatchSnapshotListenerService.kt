package dev.stammkneipe.makarra.wear

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.WearableListenerService
import dev.stammkneipe.makarra.model.WatchPaths
import dev.stammkneipe.makarra.wear.tile.TileUpdateGate

/**
 * The watch's production receive path for the phone snapshot (issue #168, ADR-021). Declared in
 * the manifest for `DATA_CHANGED` on [WatchPaths.SNAPSHOT]; Play Services starts this service for
 * every snapshot write. Each payload goes to [WatchOutbox.applySnapshotBytes], which remembers
 * the context for the watch UI (#169) and drops the commands the snapshot confirms as applied.
 * Decoding and the durable outbox drop are synchronous and small, so no coroutine is needed here;
 * the outbox sync they trigger runs on the outbox's own serialized scope.
 */
class WatchSnapshotListenerService : WearableListenerService() {
    private val outbox by lazy { WatchOutbox.create(this) }

    override fun onDataChanged(events: DataEventBuffer) {
        val payloads =
            events
                .filter { it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path == WatchPaths.SNAPSHOT }
                .mapNotNull { event ->
                    event.dataItem.data
                        ?.let { DataMap.fromByteArray(it) }
                        ?.getByteArray(WatchOutbox.PAYLOAD_KEY)
                }
        payloads.forEach { outbox.applySnapshotBytes(it) }
        // #170: a workout starting or ending changes what the tile shows (gated to one a minute).
        if (payloads.isNotEmpty()) TileUpdateGate.requestIfDue(this)
    }
}
