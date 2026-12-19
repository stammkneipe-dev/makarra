package dev.stammkneipe.makarra.wear

import android.content.Context
import android.content.pm.PackageManager
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableStatusCodes
import dev.stammkneipe.makarra.model.WatchCommand
import dev.stammkneipe.makarra.model.WatchContext
import dev.stammkneipe.makarra.model.WatchPaths
import dev.stammkneipe.makarra.model.WatchRevisionRules
import dev.stammkneipe.makarra.model.WatchWire
import dev.stammkneipe.makarra.model.awaitCallback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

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

    /**
     * Queues [command] behind the taps already waiting. An id already pending is kept once. As on
     * iOS, a newer edit or complete of a set drops that set's older pending edits (it carries the
     * newer values), and a newer finish drops an older one, so a retry sends one finish.
     */
    fun enqueue(command: WatchCommand) {
        val changed =
            synchronized(lock) {
                if (commands.any { it.id == command.id }) {
                    null
                } else {
                    commands.removeAll { pending -> command.supersedes(pending) }
                    commands.add(command)
                    store.save(commands)
                    commands.toList()
                }
            } ?: return
        onChange(changed)
    }

    /** The taps not yet confirmed by the phone, oldest first. */
    fun pending(): List<WatchCommand> = synchronized(lock) { commands.toList() }

    /** The newest snapshot the phone sent, or null before the first one. The watch UI (#169) reads it here. */
    fun latestContext(): WatchContext? = WatchContextStore.latest

    /**
     * Takes one received phone snapshot: remembers it as [latestContext] and, for a workout,
     * drops the commands its `applied` confirms. Idle and ended snapshots carry no confirmations;
     * they drop a pending finish only. An older revision of the same workout changes nothing.
     */
    fun applyContext(context: WatchContext) {
        // A late, older write of the same workout must not undo a newer one (#406 revision).
        if (WatchRevisionRules.isStale(WatchContextStore.latest, context)) return
        WatchContextStore.latest = context
        when (context) {
            is WatchContext.Workout -> dropApplied(context.snapshot.applied)
            // The workout is over: a finish still waiting has nothing left to finish.
            WatchContext.Idle, is WatchContext.Ended -> dropFinishes()
        }
    }

    private fun dropFinishes() {
        val changed =
            synchronized(lock) {
                if (commands.removeAll { it.action is WatchCommand.Action.Finish }) {
                    store.save(commands)
                    commands.toList()
                } else {
                    null
                }
            } ?: return
        onChange(changed)
    }

    /**
     * The listener entry point: decodes one received snapshot payload and [applyContext]s it.
     * Malformed bytes change nothing and return false.
     */
    fun applySnapshotBytes(bytes: ByteArray): Boolean =
        try {
            applyContext(WatchWire.decodeContext(bytes))
            true
        } catch (ignored: IllegalArgumentException) {
            // kotlinx.serialization.SerializationException is an IllegalArgumentException.
            false
        }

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

        private const val KEY_UPDATED_AT = "updated_at"

        @Volatile
        private var shared: WatchOutbox? = null
        private val sharedLock = Any()

        /**
         * The watch's outbox: persisted in SharedPreferences and synced to `/makarra/outbox`
         * on every change, followed by an empty wake-up message to a connected phone. The
         * process shares one instance (#169): the UI enqueues, the listener drops applied ids,
         * and two in-memory copies would overwrite each other's syncs.
         */
        fun create(context: Context): WatchOutbox =
            shared ?: synchronized(sharedLock) {
                shared ?: build(context.applicationContext).also { shared = it }
            }

        private fun build(appContext: Context): WatchOutbox {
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
                        // commit(), not apply(): the tap must be durable before enqueue returns,
                        // so killing the process right after it cannot lose the command.
                        prefs.edit().putString(KEY_COMMANDS, text).commit()
                    }
                }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            // One serialized, conflating sync: rapid taps cannot publish a stale list after a newer one.
            val sync = ConflatedSync(scope, sync = { pending -> syncOutbox(appContext, pending) })
            return WatchOutbox(store) { pending -> sync.submit(pending) }
        }

        /** This wear build's version name, stamped on the wire so the phone can name it; never persisted. */
        private fun wearVersion(context: Context): String? =
            runCatching {
                context.packageManager
                    .getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
                    .versionName
            }.getOrNull()

        private suspend fun syncOutbox(
            context: Context,
            commands: List<WatchCommand>,
        ) {
            val version = wearVersion(context)
            val stamped = commands.map { command -> command.copy(appVersion = version) }
            val request =
                PutDataMapRequest
                    .create(WatchPaths.OUTBOX)
                    .apply {
                        dataMap.putByteArray(WatchPaths.PAYLOAD_KEY, WatchWire.encodeCommands(stamped))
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

/** True when this newer tap makes [older] pointless to send. */
private fun WatchCommand.supersedes(older: WatchCommand): Boolean {
    val previous = older.action
    return when (val action = action) {
        is WatchCommand.Action.Edit -> previous is WatchCommand.Action.Edit && previous.target == action.target
        is WatchCommand.Action.Complete -> previous is WatchCommand.Action.Edit && previous.target == action.target
        is WatchCommand.Action.Finish -> previous is WatchCommand.Action.Finish
        WatchCommand.Action.SkipRest -> false
    }
}

/**
 * The newest phone snapshot in this process (issue #168). The listener service writes it, the
 * watch UI and workout service (#169) collect it; process-local on purpose, the next snapshot
 * write replaces it.
 */
object WatchContextStore {
    val contextFlow = MutableStateFlow<WatchContext?>(null)

    var latest: WatchContext?
        get() = contextFlow.value
        set(value) {
            contextFlow.value = value
        }
}

/**
 * Serializes outbox syncs and conflates bursts: while one sync runs, newer lists replace the
 * queued one, so the newest list is always the last one published and no stale list can overtake
 * it. A failed sync keeps its list pending and retries it with its own exponential backoff, so an
 * unchanged outbox still reaches the phone; a newer list replaces it, and a success resets the
 * backoff (#333).
 */
internal class ConflatedSync(
    private val scope: CoroutineScope,
    private val sync: suspend (List<WatchCommand>) -> Unit,
    private val backoffMillis: (attempt: Int) -> Long = ::retryDelayMillis,
) {
    private val lock = Any()
    private var pending: List<WatchCommand>? = null
    private var running = false

    fun submit(commands: List<WatchCommand>) {
        val start =
            synchronized(lock) {
                pending = commands
                if (running) {
                    false
                } else {
                    running = true
                    true
                }
            }
        if (start) scope.launch { drain() }
    }

    private suspend fun drain() {
        var attempt = 0
        while (true) {
            val next =
                synchronized(lock) {
                    val taken = pending
                    pending = null
                    if (taken == null) running = false
                    taken
                } ?: return
            try {
                sync(next)
                attempt = 0
            } catch (failure: CancellationException) {
                stop(next)
                throw failure
            } catch (ignored: ApiException) {
                attempt = waitForRetry(next, attempt)
            } catch (ignored: IllegalStateException) {
                attempt = waitForRetry(next, attempt)
            }
        }
    }

    /** Keeps [commands] for the next attempt (a newer list wins) and waits before it. */
    private suspend fun waitForRetry(
        commands: List<WatchCommand>,
        attempt: Int,
    ): Int {
        val next = attempt + 1
        synchronized(lock) { if (pending == null) pending = commands }
        try {
            delay(backoffMillis(next))
        } catch (failure: CancellationException) {
            stop(null)
            throw failure
        }
        return next
    }

    /** Ends the run after cancellation, keeping [commands] if nothing newer waits. */
    private fun stop(commands: List<WatchCommand>?) {
        synchronized(lock) {
            if (pending == null) pending = commands
            running = false
        }
    }

    internal companion object {
        /** Retry spacing after a failed sync: 1 s, 2 s, 4 s, ... up to [MAX_RETRY_MILLIS]. */
        fun retryDelayMillis(attempt: Int): Long {
            val shift = (attempt - 1).coerceIn(0, MAX_RETRY_SHIFT)
            return (RETRY_BASE_MILLIS shl shift).coerceAtMost(MAX_RETRY_MILLIS)
        }

        const val RETRY_BASE_MILLIS = 1_000L
        const val MAX_RETRY_MILLIS = 60_000L
        private const val MAX_RETRY_SHIFT = 6
    }
}

/** Awaits a Play Services [Task] through the shared [awaitCallback]; cancellation stops waiting. */
internal suspend fun <T> Task<T>.awaitResult(): T =
    awaitCallback { onResult, onFailure ->
        addOnSuccessListener(onResult)
        addOnFailureListener(onFailure)
    }
