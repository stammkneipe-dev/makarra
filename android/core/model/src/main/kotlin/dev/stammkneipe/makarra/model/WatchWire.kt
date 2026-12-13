package dev.stammkneipe.makarra.model

import kotlinx.serialization.json.Json

/** Data Layer paths (ADR-021): the phone's snapshot, the watch's command outbox. */
object WatchPaths {
    const val SNAPSHOT = "/makarra/snapshot"
    const val OUTBOX = "/makarra/outbox"
}

/**
 * The JSON both sides put into Data Layer data items. One codec in `:core:model`, so phone and
 * watch cannot drift apart. Unknown keys are ignored, so a newer peer's extra field never breaks
 * an older build.
 */
object WatchWire {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun encodeContext(context: WatchContext): ByteArray = json.encodeToString(context).encodeToByteArray()

    fun decodeContext(bytes: ByteArray): WatchContext = json.decodeFromString(bytes.decodeToString())

    fun encodeCommands(commands: List<WatchCommand>): ByteArray = json.encodeToString(commands).encodeToByteArray()

    fun decodeCommands(bytes: ByteArray): List<WatchCommand> = json.decodeFromString(bytes.decodeToString())
}
