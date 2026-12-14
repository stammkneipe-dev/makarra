package dev.stammkneipe.makarra.wear

import android.content.Context
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableStatusCodes
import dev.stammkneipe.makarra.model.HeartSample
import dev.stammkneipe.makarra.model.HeartSeries
import dev.stammkneipe.makarra.model.WatchAck
import dev.stammkneipe.makarra.model.WatchPaths
import dev.stammkneipe.makarra.model.WatchWire

/** The watch's side items to the phone (issue #169): the recorder ack, the latest heart rate, the finished series. */
interface WatchSidePort {
    suspend fun ack(ack: WatchAck)

    suspend fun heart(sample: HeartSample)

    suspend fun heartSeries(series: HeartSeries)
}

/**
 * The side items over the Data Layer (issue #169). Ack and heart are small data items like the
 * outbox; the series goes as an asset on `/makarra/heart-series`, never inside the snapshot. Each
 * write is followed by an empty wake-up message, like the outbox sync.
 */
class WearWatchSideChannel(
    context: Context,
) : WatchSidePort {
    private val appContext = context.applicationContext

    override suspend fun ack(ack: WatchAck) {
        put(WatchPaths.ACK, WatchWire.encodeAck(ack))
        wake(WatchPaths.ACK)
    }

    override suspend fun heart(sample: HeartSample) {
        put(WatchPaths.HEART, WatchWire.encodeHeart(sample))
    }

    override suspend fun heartSeries(series: HeartSeries) {
        val request =
            PutDataMapRequest
                .create(WatchPaths.HEART_SERIES)
                .apply {
                    dataMap.putAsset(WatchPaths.ASSET_KEY, Asset.createFromBytes(WatchWire.encodeHeartSeries(series)))
                    dataMap.putLong(KEY_UPDATED_AT, System.currentTimeMillis())
                }.setUrgent()
        Wearable.getDataClient(appContext).putDataItem(request.asPutDataRequest()).awaitResult()
    }

    private suspend fun put(
        path: String,
        bytes: ByteArray,
    ) {
        val request =
            PutDataMapRequest
                .create(path)
                .apply {
                    dataMap.putByteArray(WatchOutbox.PAYLOAD_KEY, bytes)
                    dataMap.putLong(KEY_UPDATED_AT, System.currentTimeMillis())
                }.setUrgent()
        Wearable.getDataClient(appContext).putDataItem(request.asPutDataRequest()).awaitResult()
    }

    private suspend fun wake(path: String) {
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
    }

    private companion object {
        const val KEY_UPDATED_AT = "updated_at"
    }
}
