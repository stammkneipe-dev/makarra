package dev.stammkneipe.makarra.wear

import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.WearableListenerService
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.data.RoomDraftStore
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.WatchPaths
import kotlinx.coroutines.runBlocking
import java.time.Instant

/**
 * The phone's production receive paths for the watch side items (issue #169): the recorder ack on
 * `/makarra/ack` and the latest heart rate on `/makarra/heart`. Like [WatchOutboxListenerService]
 * they block on their own thread until the link lands the item, and share the app graph's link
 * through [WatchLinkStore] (or build their own after a process restart for the service alone).
 */
class WatchAckListenerService : WearableListenerService() {
    private var ownDatabase: MakarraDatabase? = null
    private var ownLink: PhoneWatchLink? = null

    override fun onDataChanged(events: DataEventBuffer) {
        val payloads = payloads(events, WatchPaths.ACK)
        if (payloads.isEmpty()) return
        deliver(payloads)
    }

    /** Settles each ack on this service's thread; a failed publish loses nothing durable. */
    internal fun deliver(payloads: List<ByteArray>) {
        try {
            runBlocking {
                for (payload in payloads) link().onAckBytes(payload)
            }
        } catch (ignored: WatchTransportException) {
            // PlayWearTransport wraps Data Layer failures in this type; same retry as below.
        } catch (ignored: ApiException) {
            // Data Layer write failed; the next snapshot publish carries the settled recorder.
        } catch (ignored: IllegalStateException) {
            // Play Services or the database unavailable; same retry path as the outbox.
        }
    }

    override fun onDestroy() {
        ownDatabase?.close()
        super.onDestroy()
    }

    private fun link(): PhoneWatchLink = WatchLinkStore.current ?: ownLink ?: createOwnLink().also { ownLink = it }

    private fun createOwnLink(): PhoneWatchLink {
        val database = ownDatabase ?: MakarraDatabase.open(applicationContext).also { ownDatabase = it }
        return PhoneWatchLink(
            RoomDraftStore(database),
            DefaultWorkoutReducer(),
            Instant::now,
            defaultWatchTransport(applicationContext),
        )
    }
}

/** The `/makarra/heart` twin of [WatchAckListenerService]. */
class WatchHeartListenerService : WearableListenerService() {
    private var ownDatabase: MakarraDatabase? = null
    private var ownLink: PhoneWatchLink? = null

    override fun onDataChanged(events: DataEventBuffer) {
        val payloads = payloads(events, WatchPaths.HEART)
        if (payloads.isEmpty()) return
        try {
            runBlocking {
                for (payload in payloads) link().onHeartBytes(payload)
            }
        } catch (ignored: WatchTransportException) {
            // PlayWearTransport wraps Data Layer failures in this type; same retry as below.
        } catch (ignored: ApiException) {
            // A lost heart side item loses one sample; the next one lands within seconds.
        } catch (ignored: IllegalStateException) {
            // Play Services or the database unavailable; a later sample still lands.
        }
    }

    override fun onDestroy() {
        ownDatabase?.close()
        super.onDestroy()
    }

    private fun link(): PhoneWatchLink = WatchLinkStore.current ?: ownLink ?: createOwnLink().also { ownLink = it }

    private fun createOwnLink(): PhoneWatchLink {
        val database = ownDatabase ?: MakarraDatabase.open(applicationContext).also { ownDatabase = it }
        return PhoneWatchLink(
            RoomDraftStore(database),
            DefaultWorkoutReducer(),
            Instant::now,
            defaultWatchTransport(applicationContext),
        )
    }
}

private fun payloads(
    events: DataEventBuffer,
    path: String,
): List<ByteArray> =
    events
        .filter { it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path == path }
        .mapNotNull { event ->
            event.dataItem.data
                ?.let { DataMap.fromByteArray(it) }
                ?.getByteArray(PhoneWatchLink.PAYLOAD_KEY)
        }
