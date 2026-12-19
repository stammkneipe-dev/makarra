package dev.stammkneipe.makarra.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray

/**
 * Data Layer paths (ADR-021, issue #169): the phone's snapshot, the watch's command outbox, and
 * the watch's side items — the latest heart rate, the recorder ack, and the finished heart series.
 */
object WatchPaths {
    const val SNAPSHOT = "/makarra/snapshot"
    const val OUTBOX = "/makarra/outbox"
    const val HEART = "/makarra/heart"
    const val ACK = "/makarra/ack"
    const val HEART_SERIES = "/makarra/heart-series"
    const val WEEK = "/makarra/week"

    /** The data-map key every side item puts its JSON payload under. */
    const val PAYLOAD_KEY = "payload"

    /** The data-map key the heart-series asset is stored under. */
    const val ASSET_KEY = "asset"
}

/**
 * The JSON both sides put into Data Layer data items. One codec in `:core:model`, so phone and
 * watch cannot drift apart. Unknown keys are ignored, so a newer peer's extra field never breaks
 * an older build.
 */
object WatchWire {
    /** The one Data Layer JSON: unknown keys ignored, defaults written. [WatchWeekWire] shares it. */
    internal val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun encodeContext(context: WatchContext): ByteArray = json.encodeToString(context).encodeToByteArray()

    fun decodeContext(bytes: ByteArray): WatchContext = json.decodeFromString(bytes.decodeToString())

    fun encodeCommands(commands: List<WatchCommand>): ByteArray = json.encodeToString(commands).encodeToByteArray()

    /**
     * The outbox list, one element at a time: a command this build does not know (a newer watch's
     * action) is skipped, so the rest of the batch still applies. Bytes that are not a JSON array
     * throw, as before.
     */
    fun decodeCommands(bytes: ByteArray): List<WatchCommand> =
        json.parseToJsonElement(bytes.decodeToString()).jsonArray.mapNotNull { element ->
            try {
                json.decodeFromJsonElement(WatchCommand.serializer(), element)
            } catch (ignored: IllegalArgumentException) {
                // kotlinx.serialization.SerializationException is an IllegalArgumentException.
                null
            }
        }

    fun encodeAck(ack: WatchAck): ByteArray = json.encodeToString(ack).encodeToByteArray()

    fun decodeAck(bytes: ByteArray): WatchAck = json.decodeFromString(bytes.decodeToString())

    fun encodeHeart(sample: HeartSample): ByteArray = json.encodeToString(sample).encodeToByteArray()

    fun decodeHeart(bytes: ByteArray): HeartSample = json.decodeFromString(bytes.decodeToString())

    fun encodeHeartSeries(series: HeartSeries): ByteArray = json.encodeToString(series).encodeToByteArray()

    fun decodeHeartSeries(bytes: ByteArray): HeartSeries = json.decodeFromString(bytes.decodeToString())
}
