package dev.stammkneipe.makarra.wear

import android.content.Context
import android.net.Uri
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableStatusCodes
import dev.stammkneipe.makarra.model.WatchPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The production [PhoneWatchLink.Transport] of the `play` flavor: the Data Layer over Play Services. */
fun defaultWatchTransport(context: Context): PhoneWatchLink.Transport = PlayWearTransport(context)

/**
 * The Data Layer over Play Services, on the phone's application context (`play` flavor only;
 * the `foss` flavor has no Play Services dependency and uses [PhoneWatchLink.NoOpTransport]).
 * Client failures surface as [WatchTransportException] so the shared phone code stays
 * free of `com.google.android.gms` types.
 */
class PlayWearTransport(
    context: Context,
) : PhoneWatchLink.Transport {
    private val appContext = context.applicationContext

    override suspend fun putSnapshot(bytes: ByteArray) {
        val request =
            PutDataMapRequest
                .create(WatchPaths.SNAPSHOT)
                .apply {
                    dataMap.putByteArray(PhoneWatchLink.PAYLOAD_KEY, bytes)
                    dataMap.putLong(KEY_UPDATED_AT, System.currentTimeMillis())
                }.setUrgent()
        try {
            Wearable.getDataClient(appContext).putDataItem(request.asPutDataRequest()).awaitResult()
        } catch (failure: ApiException) {
            throw WatchTransportException(failure)
        }
    }

    override suspend fun presence(): WatchPresence =
        try {
            val nodes = Wearable.getNodeClient(appContext).connectedNodes.awaitResult()
            WatchPresence(supported = true, connected = nodes.isNotEmpty())
        } catch (failure: CancellationException) {
            throw failure
        } catch (ignored: Exception) {
            // No readable node list: name the transport, not a watch that may not be there.
            WatchPresence(supported = true, connected = false)
        }

    override suspend fun wake(path: String) {
        try {
            val nodes = Wearable.getNodeClient(appContext).connectedNodes.awaitResult()
            for (node in nodes) {
                try {
                    Wearable
                        .getMessageClient(appContext)
                        .sendMessage(node.id, path, ByteArray(0))
                        .awaitResult()
                } catch (failure: ApiException) {
                    // No connected peer loses nothing: the data item above is the channel.
                    if (failure.statusCode != WearableStatusCodes.TARGET_NODE_NOT_CONNECTED) throw failure
                }
            }
        } catch (failure: ApiException) {
            throw WatchTransportException(failure)
        }
    }

    override suspend fun putWeek(bytes: ByteArray) {
        val request =
            PutDataMapRequest
                .create(WatchPaths.WEEK)
                .apply {
                    dataMap.putByteArray(PhoneWatchLink.PAYLOAD_KEY, bytes)
                    dataMap.putLong(KEY_UPDATED_AT, System.currentTimeMillis())
                }.setUrgent()
        try {
            Wearable.getDataClient(appContext).putDataItem(request.asPutDataRequest()).awaitResult()
        } catch (failure: ApiException) {
            throw WatchTransportException(failure)
        }
    }

    override suspend fun fetchHeartSeries(): ByteArray? =
        try {
            val uri = Uri.parse("wear://" + WatchPaths.HEART_SERIES)
            val item = Wearable.getDataClient(appContext).getDataItem(uri).awaitResult()
            val data = item.data?.takeIf { it.isNotEmpty() }
            val asset = data?.let { DataMap.fromByteArray(it).getAsset(WatchPaths.ASSET_KEY) }
            if (asset == null) {
                null
            } else {
                val response = Wearable.getDataClient(appContext).getFdForAsset(asset).awaitResult()
                withContext(Dispatchers.IO) {
                    try {
                        response.inputStream.readBytes()
                    } finally {
                        response.release()
                    }
                }
            }
        } catch (ignored: ApiException) {
            null
        } catch (ignored: IllegalStateException) {
            // Play Services unavailable; the finish writes the session without heart rate.
            null
        }

    private companion object {
        const val KEY_UPDATED_AT = "updated_at"
    }
}

/** Awaits a Play Services [Task]; cancellation stops waiting but cannot cancel the task. */
private suspend fun <T> Task<T>.awaitResult(): T =
    kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { result ->
            if (continuation.isActive) continuation.resume(result)
        }
        addOnFailureListener { failure ->
            if (continuation.isActive) continuation.resumeWithException(failure)
        }
    }
