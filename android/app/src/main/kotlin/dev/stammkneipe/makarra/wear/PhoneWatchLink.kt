package dev.stammkneipe.makarra.wear

import android.content.Context
import android.net.Uri
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableStatusCodes
import dev.stammkneipe.makarra.model.DefaultWatchFlow
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.HeartSample
import dev.stammkneipe.makarra.model.WatchAck
import dev.stammkneipe.makarra.model.WatchAckDecision
import dev.stammkneipe.makarra.model.WatchCommand
import dev.stammkneipe.makarra.model.WatchContext
import dev.stammkneipe.makarra.model.WatchEnding
import dev.stammkneipe.makarra.model.WatchFlow
import dev.stammkneipe.makarra.model.WatchPaths
import dev.stammkneipe.makarra.model.WatchRecorderRules
import dev.stammkneipe.makarra.model.WatchTileRules
import dev.stammkneipe.makarra.model.WatchWeekWire
import dev.stammkneipe.makarra.model.WatchWire
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutCommand
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutReducer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The phone end of the watch data layer (issue #168, ADR-021). [publish] writes the
 * `WatchContext` to `/makarra/snapshot`; [apply] replays the watch's outbox onto the draft,
 * once per command id, in list order, at each tap's `sentAt`, and answers with a fresh
 * snapshot whose `applied` confirms what landed. A message only wakes the peer; the data
 * item is the channel. Without a [Transport] nothing is sent: use [create].
 *
 * The recorder negotiation (issue #169): [publish] asks the watch to record by showing
 * `recorder = Watch` for a `Phone` draft; [onAck] then confirms the draft as `Watch` (and reports
 * it through [onDraftApplied]) or settles it as `Phone`. Eight seconds without an ack settle it as
 * `Phone` too. Heart side items only update what the next snapshot carries and the series the finish
 * reads at the end; they never overwrite sets.
 */
class PhoneWatchLink(
    private val drafts: DraftStore,
    private val reducer: WorkoutReducer,
    clock: () -> Instant,
    private val transport: Transport = NoOpTransport,
    private val flow: WatchFlow = DefaultWatchFlow,
    runtime: WatchLinkRuntime = WatchLinkRuntime(),
) {
    /**
     * Serializes [apply] and acks against the live-workout view model's own lock: the app graph
     * passes one Mutex to both (#253).
     */
    val applyLock: Mutex = runtime.applyLock

    /**
     * The draft after [apply] or an ack changed the store, so the live screen can refresh
     * (#253). Called outside [applyLock].
     */
    var onDraftApplied: (suspend (WorkoutDraft?) -> Unit)? = null

    internal val heartTracker = WatchHeartTracker()

    /** The tile week publisher (#170); the app graph calls it from the stats callback. */
    internal val weekPublisher = WeekPublisher(transport)
    internal val ackWindow = WatchAckWindow(runtime.ackScope) { expireAck(it) }
    private val commandLedger = WatchCommandLedger(clock)

    /** The Data Layer writes and wake-up messages. The production one is [WearTransport]. */
    interface Transport {
        suspend fun putSnapshot(bytes: ByteArray)

        suspend fun wake(path: String)

        /** The bytes of the `/makarra/heart-series` asset, or null when the watch has not written it. */
        suspend fun fetchHeartSeries(): ByteArray? = null

        /** Writes the tile's week item (#170); the default sends nothing (tests, previews). */
        suspend fun putWeek(bytes: ByteArray) = Unit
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

        override suspend fun putWeek(bytes: ByteArray) {
            val request =
                PutDataMapRequest
                    .create(WatchPaths.WEEK)
                    .apply {
                        dataMap.putByteArray(PAYLOAD_KEY, bytes)
                        dataMap.putLong(KEY_UPDATED_AT, System.currentTimeMillis())
                    }.setUrgent()
            Wearable.getDataClient(appContext).putDataItem(request.asPutDataRequest()).awaitResult()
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

    // The ack window, the heart series, and the applied-command ledger live in their own
    // classes below (#169): this link only orchestrates publish, apply, ack, and heart.

    /**
     * Writes [draft] as the watch's context: idle for null, else its snapshot. Then wakes the watch.
     * A `Phone` draft is shown as `Watch` while its ack is open (the ask); once settled as `Phone`
     * it is shown as `Phone`, so the watch ends any exercise it started for it.
     */
    suspend fun publish(draft: WorkoutDraft?) {
        if (draft != null) heartTracker.pruneTo(draft.clientRequestId)
        val shown = draft?.let(ackWindow::asking)
        val context =
            if (draft == null) {
                ackWindow.clear()
                heartTracker.clear()
                WatchContext.Idle
            } else {
                WatchContext.Workout(flow.snapshot(shown ?: draft, appliedIds(), heartTracker.latestBpm()))
            }
        transport.putSnapshot(WatchWire.encodeContext(context))
        transport.wake(WatchPaths.SNAPSHOT)
    }

    /** Writes [ending] as the watch's context, so it saves (or discards) its exercise and sends the series. */
    suspend fun publishEnded(ending: WatchEnding) {
        ackWindow.cancelWait()
        transport.putSnapshot(WatchWire.encodeContext(WatchContext.Ended(ending)))
        transport.wake(WatchPaths.SNAPSHOT)
    }

    /**
     * The listener entry point for `/makarra/ack`: decodes one ack and settles the recorder with
     * it. A started ack within the window saves `recorder = Watch` and reports the draft; a refused
     * ack settles as `Phone` at once. An ack for another workout, or a late one after the timeout,
     * changes nothing. Malformed bytes return false.
     */
    suspend fun onAckBytes(bytes: ByteArray): Boolean {
        val ack =
            try {
                WatchWire.decodeAck(bytes)
            } catch (ignored: IllegalArgumentException) {
                return false
            }
        onAck(ack)
        return true
    }

    /** Settles the recorder of the open draft with one watch [ack]; see [onAckBytes]. */
    suspend fun onAck(ack: WatchAck) {
        var toPublish: WorkoutDraft? = null
        var changed: WorkoutDraft? = null
        applyLock.withLock {
            val draft = drafts.load()
            if (draft != null && !ackWindow.isLate(ack.clientRequestId)) {
                when (WatchRecorderRules.ackDecision(draft, ack)) {
                    is WatchAckDecision.Confirm -> {
                        ackWindow.cancelWait()
                        val updated =
                            if (draft.recorder == HealthRecorder.Watch) {
                                draft
                            } else {
                                draft.copy(recorder = HealthRecorder.Watch)
                            }
                        if (updated != draft) {
                            drafts.save(updated)
                            changed = updated
                        }
                        toPublish = updated
                    }
                    is WatchAckDecision.FallbackPhone -> {
                        ackWindow.settlePhone(ack.clientRequestId)
                        val updated =
                            if (draft.recorder == HealthRecorder.Watch) {
                                draft.copy(recorder = HealthRecorder.Phone).also { drafts.save(it) }
                            } else {
                                draft
                            }
                        if (updated != draft) changed = updated
                        toPublish = updated
                    }
                    WatchAckDecision.Ignore -> Unit
                }
            }
        }
        toPublish?.let { publish(it) }
        changed?.let { onDraftApplied?.invoke(it) }
    }

    /**
     * The listener entry point for `/makarra/heart`: decodes one sample, remembers its bpm for the
     * next snapshot, and appends it to the bounded series of the open workout. The snapshot itself
     * is not rewritten: only the next [publish] copies the bpm in, so sets are never overwritten.
     */
    suspend fun onHeartBytes(bytes: ByteArray): Boolean {
        val sample =
            try {
                WatchWire.decodeHeart(bytes)
            } catch (ignored: IllegalArgumentException) {
                return false
            }
        heartTracker.record(sample, drafts.load()?.clientRequestId)
        return true
    }

    /**
     * The series to write to Health Connect when [clientRequestId] finishes: the accumulated side
     * items, else a short bounded wait for the watch's `/makarra/heart-series` asset (written when
     * the phone published `Saved`). An asset of another workout counts as missing.
     */
    suspend fun seriesAtFinish(clientRequestId: String): List<HeartSample> =
        heartTracker.seriesAtFinish(clientRequestId) { transport.fetchHeartSeries() }

    /**
     * Settles an open ack window whose [WatchRecorderRules.ACK_TIMEOUT_SECONDS] ran out as `Phone`
     * and republishes, so the watch ends any exercise it started. A window already answered or
     * replaced is left alone.
     */
    suspend fun expireAck(clientRequestId: String) {
        var toPublish: WorkoutDraft? = null
        applyLock.withLock {
            if (ackWindow.consumeTimeout(clientRequestId)) {
                val draft = drafts.load()
                val settle =
                    draft != null &&
                        draft.clientRequestId == clientRequestId &&
                        draft.recorder == HealthRecorder.Phone
                if (settle) toPublish = draft
            }
        }
        toPublish?.let { publish(it) }
    }

    /**
     * Applies each new command once, in list order, saving the draft after each, then publishes
     * the result so the watch can drop what it sees in `applied`. A command with no draft is
     * kept in the ledger as ignored: it neither crashes nor creates a draft.
     */
    suspend fun apply(commands: List<WatchCommand>) {
        var appliedDraft: WorkoutDraft? = null
        var changed = false
        applyLock.withLock {
            var current = drafts.load()
            for (command in commands) {
                val draft = current
                if (commandLedger.admit(command.id) && draft != null) {
                    val result = reducer.reduce(draft, command.toWorkoutCommand(), command.sentAt)
                    current = result.draft
                    drafts.save(result.draft)
                    changed = true
                }
            }
            appliedDraft = current
            publish(current)
        }
        // Outside the lock: the live screen refreshes its state from the store's draft (#253),
        // without the link publishing a second time or the screen becoming a second source.
        if (changed) onDraftApplied?.invoke(appliedDraft)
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

    /** The remembered ids, oldest first; more than the ledger cap drops the oldest. */
    fun appliedIds(): List<String> = commandLedger.ids()

    companion object {
        /** The data-map key both writers put the JSON payload under and both listeners read. */
        const val PAYLOAD_KEY = "payload"

        /** The phone link on the real Data Layer clients of [context]. */
        fun create(
            context: Context,
            drafts: DraftStore,
            reducer: WorkoutReducer,
            clock: () -> Instant,
        ): PhoneWatchLink = PhoneWatchLink(drafts, reducer, clock, WearTransport(context))
    }
}

/**
 * The phone link's runtime seams (issue #169): the lock shared with the live-workout screen
 * (#253) and the scope of the ack timeout. Bundled so the link's constructor stays the three
 * stores plus the transport.
 */
class WatchLinkRuntime(
    val applyLock: Mutex = Mutex(),
    val ackScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
)

/** The applied-command ledger of #168: each id admitted once, the oldest forgotten past the cap. */
internal class WatchCommandLedger(
    private val clock: () -> Instant,
) {
    private val lock = Any()
    private val admitted = linkedMapOf<String, Instant>()

    fun admit(id: String): Boolean =
        synchronized(lock) {
            if (id in admitted) {
                false
            } else {
                admitted[id] = clock()
                while (admitted.size > MAX_APPLIED) admitted.remove(admitted.keys.first())
                true
            }
        }

    /** The remembered ids, oldest first. */
    fun ids(): List<String> = synchronized(lock) { admitted.keys.toList() }

    internal companion object {
        /** How many applied ids a snapshot remembers. Beyond that the oldest are forgotten. */
        const val MAX_APPLIED = 128
    }
}

/**
 * The heart side items of #169: the newest bpm for the next snapshot, and the bounded series of
 * the open workout. At most one sample per publish interval is kept, and at most
 * [WatchRecorderRules.MAX_HEART_SAMPLES] of them, newest last.
 */
internal class WatchHeartTracker {
    private val lock = Any()
    private var latestBpm: Int? = null
    private val seriesById = linkedMapOf<String, List<HeartSample>>()

    fun record(
        sample: HeartSample,
        clientRequestId: String?,
    ) {
        synchronized(lock) {
            latestBpm = sample.bpm
            if (clientRequestId != null) {
                seriesById[clientRequestId] =
                    WatchRecorderRules.appended(seriesById[clientRequestId].orEmpty(), sample)
            }
        }
    }

    /** The newest recorded bpm, copied into the next published snapshot. */
    fun latestBpm(): Int? = synchronized(lock) { latestBpm }

    /** The bounded series accumulated for [clientRequestId], oldest first. */
    fun seriesFor(clientRequestId: String): List<HeartSample> =
        synchronized(lock) {
            seriesById[clientRequestId].orEmpty()
        }

    /** Drops every other workout's series, so a finished workout cannot leak into the next. */
    fun pruneTo(clientRequestId: String) {
        synchronized(lock) { seriesById.keys.retainAll(setOf(clientRequestId)) }
    }

    fun clear() {
        synchronized(lock) {
            latestBpm = null
            seriesById.clear()
        }
    }

    /**
     * The series for [clientRequestId] at finish: the accumulated side items, else a short
     * bounded wait on [fetch] for the watch's asset. Another workout's asset counts as missing.
     */
    suspend fun seriesAtFinish(
        clientRequestId: String,
        fetch: suspend () -> ByteArray?,
    ): List<HeartSample> {
        val local = seriesFor(clientRequestId)
        if (local.isNotEmpty()) return local
        var found: List<HeartSample>? = null
        repeat(FETCH_ATTEMPTS) {
            if (found == null) {
                val bytes = fetch()
                if (bytes == null) {
                    delay(FETCH_DELAY_MILLIS)
                } else {
                    found = decodeSeries(bytes, clientRequestId)
                }
            }
        }
        return found ?: seriesFor(clientRequestId)
    }

    private fun decodeSeries(
        bytes: ByteArray,
        clientRequestId: String,
    ): List<HeartSample> {
        val series =
            try {
                WatchWire.decodeHeartSeries(bytes)
            } catch (ignored: IllegalArgumentException) {
                return emptyList()
            }
        return if (series.clientRequestId == clientRequestId) {
            WatchRecorderRules.boundedSeries(series.samples)
        } else {
            emptyList()
        }
    }

    internal companion object {
        /** Bounded waits for the heart-series asset at finish: attempts and their spacing. */
        const val FETCH_ATTEMPTS = 12
        const val FETCH_DELAY_MILLIS = 250L
    }
}

/**
 * The ack window of #169: one workout at a time may be asked to record, for
 * [WatchRecorderRules.ACK_TIMEOUT_SECONDS]; a timeout or a refusal settles it as `Phone`, and a
 * late ack after that is ignored. The timer calls [onExpire] on [scope].
 */
internal class WatchAckWindow(
    private val scope: CoroutineScope,
    private val onExpire: suspend (String) -> Unit,
) {
    private val lock = Any()
    private var awaitingId: String? = null
    private var settledPhoneId: String? = null
    private var job: Job? = null

    /** The draft as the next snapshot shows it, opening the window for a `Phone` draft once. */
    fun asking(draft: WorkoutDraft): WorkoutDraft {
        if (draft.recorder != HealthRecorder.Phone) return draft
        return synchronized(lock) {
            when {
                settledPhoneId == draft.clientRequestId -> draft
                awaitingId == draft.clientRequestId -> draft.copy(recorder = HealthRecorder.Watch)
                else -> {
                    awaitingId = draft.clientRequestId
                    job?.cancel()
                    job =
                        scope.launch {
                            delay(ACK_TIMEOUT_MILLIS)
                            onExpire(draft.clientRequestId)
                        }
                    draft.copy(recorder = HealthRecorder.Watch)
                }
            }
        }
    }

    /** True when [clientRequestId] already settled as `Phone`: a late ack changes nothing. */
    fun isLate(clientRequestId: String): Boolean =
        synchronized(lock) {
            settledPhoneId == clientRequestId && awaitingId != clientRequestId
        }

    fun cancelWait() {
        synchronized(lock) {
            awaitingId = null
            job?.cancel()
            job = null
        }
    }

    /** Settles the open window of [clientRequestId] as `Phone` (a refused ack). */
    fun settlePhone(clientRequestId: String) {
        synchronized(lock) {
            if (awaitingId == clientRequestId) {
                awaitingId = null
                job?.cancel()
                job = null
                settledPhoneId = clientRequestId
            }
        }
    }

    /** Consumes an expired window: true only when [clientRequestId] was still awaiting its ack. */
    fun consumeTimeout(clientRequestId: String): Boolean =
        synchronized(lock) {
            if (awaitingId == clientRequestId) {
                awaitingId = null
                job = null
                settledPhoneId = clientRequestId
                true
            } else {
                false
            }
        }

    fun clear() {
        synchronized(lock) {
            awaitingId = null
            settledPhoneId = null
            job?.cancel()
            job = null
        }
    }

    internal companion object {
        /** The ack timeout of ADR-021 in milliseconds: eight seconds to answer. */
        const val ACK_TIMEOUT_MILLIS = 8_000L
    }
}

/**
 * Writes the tile's week item from a fresh stats refresh (#170): the current week's strength
 * count against its target, then wakes the watch so its tile can refresh. No week in the
 * response publishes nothing. A Data Layer failure loses nothing durable: the next stats
 * refresh publishes again, and this never fails the refresh that called it.
 */
internal class WeekPublisher(
    private val transport: PhoneWatchLink.Transport,
) {
    suspend fun publish(response: WeeksResponse) {
        val week = WatchTileRules.weekFrom(response) ?: return
        try {
            transport.putWeek(WatchWeekWire.encode(week))
            transport.wake(WatchPaths.WEEK)
        } catch (failure: CancellationException) {
            throw failure
        } catch (ignored: ApiException) {
            // No connected watch; the stats refresh itself already landed.
        } catch (ignored: IllegalStateException) {
            // Play Services unavailable on this device; the tile keeps its last week.
        }
    }
}

/** One watch tap as the phone reducer's command, at the tap's own time. */
private fun WatchCommand.toWorkoutCommand(): WorkoutCommand =
    when (val action = action) {
        is WatchCommand.Action.Complete ->
            WorkoutCommand.CompleteSet(action.target.exerciseId, action.target.setId, action.reps, action.weightKg)
        is WatchCommand.Action.Edit ->
            WorkoutCommand.EditSet(action.target.exerciseId, action.target.setId, action.reps, action.weightKg)
        WatchCommand.Action.SkipRest -> WorkoutCommand.SkipRest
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
