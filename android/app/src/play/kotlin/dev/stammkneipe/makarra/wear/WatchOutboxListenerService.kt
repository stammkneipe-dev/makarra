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
 * The phone's production receive path for the watch outbox (issue #168, ADR-021). Declared in
 * the manifest for `DATA_CHANGED` on [WatchPaths.OUTBOX]; Play Services starts this service for
 * every outbox write, whether or not the app UI is running. Each payload goes to
 * [PhoneWatchLink.applyBytes], which applies new ids once and answers with a fresh snapshot.
 *
 * [onDataChanged] runs on the listener service's own thread, so it blocks there until the apply
 * lands: returning first would let the process die before the draft is saved. A failed apply
 * loses nothing durable: the watch keeps its outbox until a snapshot confirms the ids.
 *
 * The link is [WatchLinkStore.current] when the app graph is built; after a process restart for
 * this service alone, it builds its own link over a short-lived database, like `WorkoutService`.
 */
class WatchOutboxListenerService : WearableListenerService() {
    private var ownDatabase: MakarraDatabase? = null
    private var ownLink: PhoneWatchLink? = null

    override fun onDataChanged(events: DataEventBuffer) {
        val payloads =
            events
                .filter { it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path == WatchPaths.OUTBOX }
                .mapNotNull { event ->
                    event.dataItem.data
                        ?.let { DataMap.fromByteArray(it) }
                        ?.getByteArray(PhoneWatchLink.PAYLOAD_KEY)
                }
        if (payloads.isEmpty()) return
        deliver(payloads)
    }

    /** Applies each payload on this service's thread; a failed apply loses nothing durable. */
    internal fun deliver(payloads: List<ByteArray>) {
        try {
            runBlocking {
                for (payload in payloads) link().applyBytes(payload)
            }
        } catch (ignored: WatchTransportException) {
            // PlayWearTransport wraps Data Layer failures in this type; same retry as below.
        } catch (ignored: ApiException) {
            // Data Layer write failed; the watch resyncs its whole outbox on the next change.
        } catch (ignored: IllegalStateException) {
            // Play Services or the database unavailable; same retry path as above.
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
