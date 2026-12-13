package dev.stammkneipe.makarra.wear

import android.content.Context
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableStatusCodes
import dev.stammkneipe.makarra.model.WatchCommand
import dev.stammkneipe.makarra.model.WatchPaths
import dev.stammkneipe.makarra.model.WatchWire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The watch's command queue (issue #168, ADR-021). Every tap lands here first and is stored
 * locally, so it survives the process; [onChange] then puts the whole pending list into
 * `/makarra/outbox` for the phone. The phone confirms by listing ids in the snapshot's
 * [dev.stammkneipe.makarra.model.WatchSnapshot.applied]; [dropApplied] removes those.
 * Taps are never sent by message alone: the data item is the channel, a message only wakes.
 */
class WatchOutbox(
    private val store: Store = MemoryStore(),
    private val onChange: (List<WatchCommand>) -> Unit = {},
) {
    /** Synchronous local storage, so taps are durable before any coroutine runs. */
    interface Store {
        fun load(): List<WatchCommand>

        fun save(commands: List<WatchCommand>)
    }

    /** Process-local storage. Tests and previews; the watch itself uses [create]. */
    class MemoryStore(
        initial: List<WatchCommand> = emptyList(),
    ) : Store {
        private var commands: List<WatchCommand> = initial.toList()

        override fun load(): List<WatchCommand> = commands

        override fun save(commands: List<WatchCommand>) {
            this.commands = commands.toList()
        }
    }

    private val lock = Any()
    private val commands: MutableList<WatchCommand> = store.load().toMutableList()

    /** Queues [command] behind the taps already waiting. An id already pending is kept once. */
    fun enqueue(command: WatchCommand) {
        val changed =
            synchronized(lock) {
                if (commands.any { it.id == command.id }) {
                    null
                } else {
                    commands.add(command)
                    store.save(commands)
                    commands.toList()
                }
            } ?: return
        onChange(changed)
    }

    /** The taps not yet confirmed by the phone, oldest first. */
    fun pending(): List<WatchCommand> = synchronized(lock) { commands.toList() }

    /** Drops the commands the latest snapshot lists as applied, then syncs what is left. */
    fun dropApplied(ids: List<String>) {
        if (ids.isEmpty()) return
        val dropped = ids.toSet()
        val changed =
            synchronized(lock) {
                val before = commands.size
                commands.removeAll { it.id in dropped }
                if (commands.size == before) {
                    null
                } else {
                    store.save(commands)
                    commands.toList()
                }
            } ?: return
        onChange(changed)
    }

    companion object {
        private const val PREFS_NAME = "makarra-watch-outbox"
        private const val KEY_COMMANDS = "commands"
        private const val KEY_PAYLOAD = "payload"
        private const val KEY_UPDATED_AT = "updated_at"

        /**
         * The watch's outbox: persisted in SharedPreferences and synced to `/makarra/outbox`
         * on every change, followed by an empty wake-up message to a connected phone.
         */
        fun create(context: Context): WatchOutbox {
            val appContext = context.applicationContext
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val store =
                object : Store {
                    override fun load(): List<WatchCommand> =
                        prefs.getString(KEY_COMMANDS, null)?.let { text ->
                            try {
                                WatchWire.decodeCommands(text.encodeToByteArray())
                            } catch (ignored: SerializationException) {
                                emptyList()
                            }
                        } ?: emptyList()

                    override fun save(commands: List<WatchCommand>) {
                        val text = WatchWire.encodeCommands(commands).decodeToString()
                        prefs.edit().putString(KEY_COMMANDS, text).apply()
                    }
                }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            return WatchOutbox(store) { pending ->
                scope.launch { syncOutbox(appContext, pending) }
            }
        }

        private suspend fun syncOutbox(
            context: Context,
            commands: List<WatchCommand>,
        ) {
            val request =
                PutDataMapRequest
                    .create(WatchPaths.OUTBOX)
                    .apply {
                        dataMap.putByteArray(KEY_PAYLOAD, WatchWire.encodeCommands(commands))
                        dataMap.putLong(KEY_UPDATED_AT, System.currentTimeMillis())
                    }.setUrgent()
            Wearable.getDataClient(context).putDataItem(request.asPutDataRequest()).awaitResult()
            wake(context)
        }

        private suspend fun wake(context: Context) {
            val nodes = Wearable.getNodeClient(context).connectedNodes.awaitResult()
            for (node in nodes) {
                try {
                    Wearable
                        .getMessageClient(context)
                        .sendMessage(node.id, WatchPaths.OUTBOX, ByteArray(0))
                        .awaitResult()
                } catch (failure: ApiException) {
                    // No connected peer loses nothing: the data item above is the channel.
                    if (failure.statusCode != WearableStatusCodes.TARGET_NODE_NOT_CONNECTED) throw failure
                }
            }
        }
    }
}

/** Awaits a Play Services [Task]; cancellation stops waiting but cannot cancel the task. */
internal suspend fun <T> Task<T>.awaitResult(): T =
    suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { result ->
            if (continuation.isActive) continuation.resume(result)
        }
        addOnFailureListener { failure ->
            if (continuation.isActive) continuation.resumeWithException(failure)
        }
    }
