package dev.stammkneipe.makarra.wear

import android.content.Context
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableStatusCodes
import dev.stammkneipe.makarra.model.DefaultWatchFlow
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.WatchCommand
import dev.stammkneipe.makarra.model.WatchContext
import dev.stammkneipe.makarra.model.WatchFlow
import dev.stammkneipe.makarra.model.WatchPaths
import dev.stammkneipe.makarra.model.WatchWire
import dev.stammkneipe.makarra.model.WorkoutCommand
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutReducer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The phone end of the watch data layer (issue #168, ADR-021). [publish] writes the
 * `WatchContext` to `/makarra/snapshot`; [apply] replays the watch's outbox onto the draft,
 * once per command id, in list order, at each tap's `sentAt`, and answers with a fresh
 * snapshot whose `applied` confirms what landed. A message only wakes the peer; the data
 * item is the channel. Without a [Transport] nothing is sent: use [create].
 */
class PhoneWatchLink(
    private val drafts: DraftStore,
    private val reducer: WorkoutReducer,
    private val clock: () -> Instant,
    private val transport: Transport = NoOpTransport,
    private val flow: WatchFlow = DefaultWatchFlow,
) {
    /** The Data Layer writes and wake-up messages. The production one is [WearTransport]. */
    interface Transport {
        suspend fun putSnapshot(bytes: ByteArray)

        suspend fun wake(path: String)
    }

    /** Sends nothing. The three-argument constructor's default, for tests and previews. */
    data object NoOpTransport : Transport {
        override suspend fun putSnapshot(bytes: ByteArray) = Unit

        override suspend fun wake(path: String) = Unit
    }

    /** The Data Layer over Play Services, on the phone's application context. */
    class WearTransport(
        context: Context,
    ) : Transport {
        private val appContext = context.applicationContext

        override suspend fun putSnapshot(bytes: ByteArray) {
            val request =
                PutDataMapRequest
                    .create(WatchPaths.SNAPSHOT)
                    .apply {
                        dataMap.putByteArray(PAYLOAD_KEY, bytes)
                        dataMap.putLong(KEY_UPDATED_AT, System.currentTimeMillis())
                    }.setUrgent()
            Wearable.getDataClient(appContext).putDataItem(request.asPutDataRequest()).awaitResult()
        }

        override suspend fun wake(path: String) {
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

    private val applyLock = Mutex()
    private val ledgerLock = Any()

    /** Command ids this phone has applied (or ignored), oldest first, at most [MAX_APPLIED]. */
    private val ledger = linkedMapOf<String, Instant>()

    /** Writes [draft] as the watch's context: idle for null, else its snapshot. Then wakes the watch. */
    suspend fun publish(draft: WorkoutDraft?) {
        val context =
            if (draft == null) {
                WatchContext.Idle
            } else {
                WatchContext.Workout(flow.snapshot(draft, appliedIds(), heartRateBpm = null))
            }
        transport.putSnapshot(WatchWire.encodeContext(context))
        transport.wake(WatchPaths.SNAPSHOT)
    }

    /**
     * Applies each new command once, in list order, saving the draft after each, then publishes
     * the result so the watch can drop what it sees in `applied`. A command with no draft is
     * kept in the ledger as ignored: it neither crashes nor creates a draft.
     */
    suspend fun apply(commands: List<WatchCommand>) {
        applyLock.withLock {
            var current = drafts.load()
            for (command in commands) {
                val draft = current
                if (admit(command.id) && draft != null) {
                    val result = reducer.reduce(draft, command.toWorkoutCommand(), command.sentAt)
                    current = result.draft
                    drafts.save(result.draft)
                }
            }
            publish(current)
        }
    }

    /**
     * The listener entry point: decodes one received outbox payload and [apply]s it.
     * Malformed bytes apply nothing and return false, so a bad item never crashes the
     * receiver and the next good sync still lands.
     */
    suspend fun applyBytes(bytes: ByteArray): Boolean {
        val commands =
            try {
                WatchWire.decodeCommands(bytes)
            } catch (ignored: IllegalArgumentException) {
                // kotlinx.serialization.SerializationException is an IllegalArgumentException.
                return false
            }
        apply(commands)
        return true
    }

    /** The remembered ids, oldest first; more than [MAX_APPLIED] drops the oldest. */
    fun appliedIds(): List<String> = synchronized(ledgerLock) { ledger.keys.toList() }

    private fun admit(id: String): Boolean =
        synchronized(ledgerLock) {
            if (id in ledger) {
                false
            } else {
                ledger[id] = clock()
                while (ledger.size > MAX_APPLIED) ledger.remove(ledger.keys.first())
                true
            }
        }

    private fun WatchCommand.toWorkoutCommand(): WorkoutCommand =
        when (val action = action) {
            is WatchCommand.Action.Complete ->
                WorkoutCommand.CompleteSet(action.target.exerciseId, action.target.setId, action.reps, action.weightKg)
            is WatchCommand.Action.Edit ->
                WorkoutCommand.EditSet(action.target.exerciseId, action.target.setId, action.reps, action.weightKg)
            WatchCommand.Action.SkipRest -> WorkoutCommand.SkipRest
        }

    companion object {
        /** The data-map key both writers put the JSON payload under and both listeners read. */
        const val PAYLOAD_KEY = "payload"

        /** How many applied ids a snapshot remembers. Beyond that the oldest are forgotten. */
        const val MAX_APPLIED = 128

        /** The phone link on the real Data Layer clients of [context]. */
        fun create(
            context: Context,
            drafts: DraftStore,
            reducer: WorkoutReducer,
            clock: () -> Instant,
        ): PhoneWatchLink = PhoneWatchLink(drafts, reducer, clock, WearTransport(context))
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
