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
 * outbox, and both are followed by an empty wake-up message (#333): the listener service may only
 * be started by it. The series goes as an asset on `/makarra/heart-series`, never inside the
 * snapshot; the phone reads it at finish, so it wakes nobody.
 *
 * The Data Layer effects are constructor parameters so a unit test can see which path woke.
 */
class WearWatchSideChannel private constructor(
    private val writeData: suspend (path: String, bytes: ByteArray) -> Unit,
    private val wakePeer: suspend (path: String) -> Unit,
    private val writeSeries: suspend (series: HeartSeries) -> Unit,
) : WatchSidePort {
    constructor(context: Context) : this(
        writeData = { path, bytes -> putData(context.applicationContext, path, bytes) },
        wakePeer = { path -> wake(context.applicationContext, path) },
        writeSeries = { series -> putSeries(context.applicationContext, series) },
    )

    /** Test seam: the small-item effects without Play Services. */
    internal constructor(
        writeData: suspend (path: String, bytes: ByteArray) -> Unit,
        wakePeer: suspend (path: String) -> Unit,
    ) : this(writeData, wakePeer, writeSeries = {})

    override suspend fun ack(ack: WatchAck) {
        writeData(WatchPaths.ACK, WatchWire.encodeAck(ack))
        wakePeer(WatchPaths.ACK)
    }

    override suspend fun heart(sample: HeartSample) {
        writeData(WatchPaths.HEART, WatchWire.encodeHeart(sample))
        wakePeer(WatchPaths.HEART)
    }

    override suspend fun heartSeries(series: HeartSeries) {
        writeSeries(series)
    }

    private companion object {
        const val KEY_UPDATED_AT = "updated_at"

        suspend fun putData(
            context: Context,
            path: String,
            bytes: ByteArray,
        ) {
            val request =
                PutDataMapRequest
                    .create(path)
                    .apply {
                        dataMap.putByteArray(WatchPaths.PAYLOAD_KEY, bytes)
                        dataMap.putLong(KEY_UPDATED_AT, System.currentTimeMillis())
                    }.setUrgent()
            Wearable.getDataClient(context).putDataItem(request.asPutDataRequest()).awaitResult()
        }

        suspend fun putSeries(
            context: Context,
            series: HeartSeries,
        ) {
            val request =
                PutDataMapRequest
                    .create(WatchPaths.HEART_SERIES)
                    .apply {
                        dataMap.putAsset(
                            WatchPaths.ASSET_KEY,
                            Asset.createFromBytes(WatchWire.encodeHeartSeries(series)),
                        )
                        dataMap.putLong(KEY_UPDATED_AT, System.currentTimeMillis())
                    }.setUrgent()
            Wearable.getDataClient(context).putDataItem(request.asPutDataRequest()).awaitResult()
        }

        suspend fun wake(
            context: Context,
            path: String,
        ) {
            val nodes = Wearable.getNodeClient(context).connectedNodes.awaitResult()
            for (node in nodes) {
                try {
                    Wearable
                        .getMessageClient(context)
                        .sendMessage(node.id, path, ByteArray(0))
                        .awaitResult()
                } catch (failure: ApiException) {
                    // No connected peer loses nothing: the data item above is the channel.
                    if (failure.statusCode != WearableStatusCodes.TARGET_NODE_NOT_CONNECTED) throw failure
                }
            }
        }
    }
}
