package dev.stammkneipe.makarra.ui.tracking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.data.DeleteSessionExercisePayload
import dev.stammkneipe.makarra.data.DeleteSessionPayload
import dev.stammkneipe.makarra.data.DeleteSetPayload
import dev.stammkneipe.makarra.data.PatchSessionPayload
import dev.stammkneipe.makarra.data.PatchSetPayload
import dev.stammkneipe.makarra.data.encodeOutboxPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Cleared
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseBlocks
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.NewSessionExercise
import dev.stammkneipe.makarra.model.NewSet
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionChange
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetPatch
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.changed
import dev.stammkneipe.makarra.model.flowEntries
import dev.stammkneipe.makarra.model.isCardio
import dev.stammkneipe.makarra.model.isTimed
import dev.stammkneipe.makarra.model.orderOf
import dev.stammkneipe.makarra.model.orderWith
import dev.stammkneipe.makarra.model.withSet
import dev.stammkneipe.makarra.model.withoutEntry
import dev.stammkneipe.makarra.model.withoutSet
import dev.stammkneipe.makarra.network.MakarraJson
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.isOffline
import dev.stammkneipe.makarra.ui.planning.signedIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException

/**
 * One logged workout in the history detail. [session] is null while nothing is known and when the server
 * no longer has it ([gone]). [saving] is true while any edit waits for its turn. [queued] means an edit
 * waits in the outbox because the server did not answer. [failure] is the last refused edit, shown once.
 */
data class WorkoutEditorState(
    val session: Session? = null,
    val loading: Boolean = true,
    val gone: Boolean = false,
    val editing: Boolean = false,
    val saving: Boolean = false,
    val changed: Boolean = false,
    val queued: Boolean = false,
    val deleted: Boolean = false,
    val failure: ApiFailure? = null,
) {
    val strength: StrengthSession?
        get() = (session as? Session.Strength)?.session
}

/** What the workout detail can do, so the screen takes no ViewModel. */
@Suppress("TooManyFunctions") // One action per editor control, like iOS WorkoutEditor.
interface WorkoutEditorActions {
    fun toggleEditing()

    fun dismissFailure()

    fun stepReps(
        setId: String,
        delta: Int,
    )

    fun setWeight(
        setId: String,
        weightKg: Double,
    )

    fun stepHold(
        setId: String,
        delta: Int,
    )

    fun stepCardioDuration(
        setId: String,
        delta: Int,
    )

    fun stepCardioLevel(
        setId: String,
        delta: Int,
    )

    fun setType(
        setId: String,
        type: SetType,
    )

    fun stepRpe(
        setId: String,
        delta: Int,
    )

    fun stepRir(
        setId: String,
        delta: Int,
    )

    fun toggleWarmup(setId: String)

    fun deleteSet(setId: String)

    fun addSet(entryId: String)

    fun addWarmup(entryId: String)

    fun deleteExercise(entryId: String)

    fun setDate(date: CalendarDate)

    fun setNotes(text: String)

    fun canMove(
        entryId: String,
        move: ExerciseMove,
    ): Boolean

    fun move(
        entryId: String,
        move: ExerciseMove,
    )

    fun canLink(entryId: String): Boolean

    fun letter(entryId: String): String?

    fun link(entryId: String)

    fun unlink(entryId: String)

    fun delete()
}

/**
 * Edits one logged workout in place, port of iOS `WorkoutEditor`. Every change is its own request through
 * one FIFO lock, read from the latest stored copy when its turn comes and carrying only the changed fields,
 * so a quick weight edit and a reps tap never overwrite each other (iOS #43). After each write the session
 * is read again, so the screen shows what the server stored.
 *
 * Offline (network or 503) a patch or delete is queued in the outbox and applied to the shown copy; later
 * edits of the same workout queue behind it, so the server gets them in order. Adding a set or an
 * exercise needs the ids the server makes, so offline it fails with the offline message instead.
 */
@Suppress("TooManyFunctions") // One method per editor control, like iOS WorkoutEditor.
class WorkoutEditorViewModel(
    private val deps: TrackingDeps,
    private val sessionId: String,
    initial: Session? = null,
) : ViewModel(),
    WorkoutEditorActions {
    private val mutableState = MutableStateFlow(WorkoutEditorState(session = initial, loading = initial == null))
    val state: StateFlow<WorkoutEditorState> = mutableState.asStateFlow()

    /** Serializes every write; kotlinx Mutex grants the lock first come, first served. */
    private val writes = Mutex()
    private var pending = 0

    /** The mirror's copy first, then the server's. Offline the mirror stays; a 404 means it is gone. */
    suspend fun load() {
        if (mutableState.value.session == null) {
            val mirrored = deps.mirror.sessions().firstOrNull { it.id == sessionId }
            mutableState.update { it.copy(session = mirrored ?: it.session) }
        }
        writes.withLock { reload() }
        mutableState.update { it.copy(loading = false) }
    }

    /** "Bearbeiten" / "Fertig". Leaving edit mode after a write refreshes the mirror for the offline lists. */
    override fun toggleEditing() {
        val leaving = mutableState.value.editing
        mutableState.update { it.copy(editing = !it.editing) }
        if (leaving && mutableState.value.changed) {
            track { signedIn(deps.onUnauthorized) { deps.mirror.refreshSessions() } }
        }
    }

    override fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    /** One stepper tap on the reps, 1…100, from the stored reps when its turn comes. */
    override fun stepReps(
        setId: String,
        delta: Int,
    ) = editSet(setId) { set ->
        val reps = (set.reps + delta).coerceIn(REPS)
        SetPatch(reps = reps).takeIf { reps != set.reps && set.durationS == null }
    }

    /** The typed weight; 0 is bodyweight, like the live workout. */
    override fun setWeight(
        setId: String,
        weightKg: Double,
    ) = editSet(setId) { set ->
        SetPatch(weightKg = weightKg).takeIf { weightKg in WEIGHT && weightKg != set.weightKg }
    }

    /** Seconds of a time set in 5 s steps (ADR-016); the weight stays. */
    override fun stepHold(
        setId: String,
        delta: Int,
    ) = editSet(setId) { set ->
        val held = set.durationS ?: return@editSet null
        val seconds = (held + delta * HOLD_STEP).coerceIn(HOLD)
        SetPatch(durationS = seconds).takeIf { seconds != held }
    }

    /** Duration of a cardio interval in half minutes. */
    override fun stepCardioDuration(
        setId: String,
        delta: Int,
    ) = editSet(setId) { set ->
        val current = set.durationS ?: return@editSet null
        val seconds = (current + delta * CARDIO_STEP).coerceIn(CARDIO)
        SetPatch(durationS = seconds).takeIf { seconds != current }
    }

    /** Level of a cardio interval; below 0 clears it. */
    override fun stepCardioLevel(
        setId: String,
        delta: Int,
    ) = editSet(setId) { set ->
        val next = ((set.level ?: -1) + delta).takeIf { it >= 0 }?.coerceAtMost(LEVEL.last)
        SetPatch(level = Cleared(next)).takeIf { next != set.level }
    }

    /** Set type of a work set (issue #288). */
    override fun setType(
        setId: String,
        type: SetType,
    ) = editSet(setId) { set -> SetPatch(setType = type).takeIf { type != set.setType } }

    /** RPE in half steps, 1…10; the first tap sets 8. */
    override fun stepRpe(
        setId: String,
        delta: Int,
    ) = editSet(setId) { set ->
        val rpe = set.rpe?.let { (it + delta * RPE_STEP).coerceIn(RPE_MIN, RPE_MAX) } ?: DEFAULT_RPE
        SetPatch(rpe = Cleared(rpe)).takeIf { rpe != set.rpe }
    }

    /** RIR, 0…10; the first tap sets 2. */
    override fun stepRir(
        setId: String,
        delta: Int,
    ) = editSet(setId) { set ->
        val rir = set.rir?.let { (it + delta).coerceIn(RIR) } ?: DEFAULT_RIR
        SetPatch(rir = Cleared(rir)).takeIf { rir != set.rir }
    }

    /** Warm-up or work set (ADR-009); a cardio interval has no warm-up. */
    override fun toggleWarmup(setId: String) =
        editSet(setId) { set ->
            val cardio = strengthEntryOf(setId)?.isCardio == true
            SetPatch(warmup = !set.warmup).takeUnless { cardio }
        }

    override fun deleteSet(setId: String) =
        write { session ->
            if (session.entryOfSet(setId) == null) return@write
            send(
                queued =
                    queued(OutboxKind.DeleteSet, DeleteSetPayload.serializer(), DeleteSetPayload(sessionId, setId)),
                local = { it.withoutSet(setId) },
            ) { deps.api.deleteSet(setId) }
        }

    /** Copies the last work set, so "one more like that" is one tap; a cardio entry copies the interval. */
    override fun addSet(entryId: String) =
        write { session ->
            val entry = session.exercises.firstOrNull { it.id == entryId } ?: return@write
            val last = entry.sets.lastOrNull()
            val set =
                when {
                    entry.isTimed -> NewSet(1, last?.weightKg ?: 0.0, last?.durationS ?: HOLD_START, null, null)
                    entry.isCardio ->
                        NewSet(1, 0.0, last?.durationS ?: CARDIO_START, last?.distanceM, last?.level)
                    else -> NewSet(last?.reps ?: DEFAULT_REPS, last?.weightKg ?: 0.0, distanceM = null, level = null)
                }
            send(queued = null, local = { it }) { deps.api.addSet(entryId, set, warmup = false) }
        }

    /** Copies the last warm-up, or adds the empty bar for 10; a time warm-up holds half the first set. */
    override fun addWarmup(entryId: String) =
        write { session ->
            val entry = session.exercises.firstOrNull { it.id == entryId }
            if (entry == null || entry.isCardio) return@write
            val last = entry.warmupSets.lastOrNull()
            val set =
                if (entry.isTimed) {
                    val half = maxOf(HOLD_STEP, (entry.sets.firstOrNull()?.durationS ?: HOLD_START) / 2)
                    NewSet(1, 0.0, last?.durationS ?: half, null, null)
                } else {
                    NewSet(last?.reps ?: WARMUP_REPS, last?.weightKg ?: BAR_KG, distanceM = null, level = null)
                }
            send(queued = null, local = { it }) { deps.api.addSet(entryId, set, warmup = true) }
        }

    /** One set to fill in: 8 reps at bodyweight, a 30 s hold, or a 5 minute interval. Bike is a session. */
    fun addExercise(exercise: Exercise) =
        write {
            if (exercise.kind == ExerciseKind.Bike) return@write
            val set =
                when {
                    exercise.kind == ExerciseKind.Cardio -> NewSet(1, 0.0, CARDIO_START, null, null)
                    exercise.measure == ExerciseMeasure.Time -> NewSet(1, 0.0, HOLD_START, null, null)
                    else -> NewSet(DEFAULT_REPS, 0.0, distanceM = null, level = null)
                }
            val entry = NewSessionExercise(exercise.id, null, null, emptyList(), listOf(set))
            send(queued = null, local = { it }) { deps.api.addSessionExercise(sessionId, entry) }
        }

    override fun deleteExercise(entryId: String) =
        write { session ->
            if (session.exercises.none { it.id == entryId }) return@write
            val payload = DeleteSessionExercisePayload(sessionId, entryId)
            send(
                queued = queued(OutboxKind.DeleteSessionExercise, DeleteSessionExercisePayload.serializer(), payload),
                local = { it.withoutEntry(entryId) },
            ) { deps.api.deleteSessionExercise(entryId) }
        }

    /** A day after Berlin today is refused; the date picker does not offer one either. */
    override fun setDate(date: CalendarDate) =
        write { session ->
            if (date == session.performedOn || date.iso > deps.today().iso) return@write
            change(SessionChange.PerformedOn(date))
        }

    /** Blank notes are cleared to null. */
    override fun setNotes(text: String) =
        write { session ->
            val next = text.trim().take(NOTES_MAX).ifEmpty { null }
            if (next == session.notes) return@write
            change(SessionChange.Notes(next))
        }

    override fun canMove(
        entryId: String,
        move: ExerciseMove,
    ): Boolean {
        val entries =
            mutableState.value.strength
                ?.exercises
                .orEmpty()
        val index = entries.indexOfFirst { it.id == entryId }
        return index != -1 && ExerciseBlocks.moved(entries.flowEntries(), index, move) != null
    }

    /** "An den Anfang", "Nach oben", "Nach unten" (issue #92): one PATCH with the whole order. */
    override fun move(
        entryId: String,
        move: ExerciseMove,
    ) = write { session ->
        val entries = session.exercises
        val index = entries.indexOfFirst { it.id == entryId }
        val reordering = ExerciseBlocks.moved(entries.flowEntries(), index, move) ?: return@write
        change(SessionChange.Order(entries.orderOf(reordering)))
    }

    override fun canLink(entryId: String): Boolean {
        val entries =
            mutableState.value.strength
                ?.exercises
                .orEmpty()
        return ExerciseBlocks.linked(entries.flowEntries(), entries.indexOfFirst { it.id == entryId }) != null
    }

    /** "A" … "D" of a superset member (ADR-012). */
    override fun letter(entryId: String): String? {
        val entries =
            mutableState.value.strength
                ?.exercises
                .orEmpty()
        return ExerciseBlocks.letter(entries.flowEntries(), entries.indexOfFirst { it.id == entryId })
    }

    /** "Mit nächster Übung verbinden": every changed number in one order PATCH, so the group never half-forms. */
    override fun link(entryId: String) =
        write { session ->
            val entries = session.exercises
            val numbers = ExerciseBlocks.linked(entries.flowEntries(), entries.indexOfFirst { it.id == entryId })
            if (numbers != null) change(SessionChange.Order(entries.orderWith(numbers)))
        }

    /** "Supersatz auflösen". */
    override fun unlink(entryId: String) =
        write { session ->
            val entries = session.exercises
            val index = entries.indexOfFirst { it.id == entryId }
            if (index == -1) return@write
            val numbers = ExerciseBlocks.unlinked(entries.flowEntries(), index)
            if (numbers != entries.map { it.superset }) change(SessionChange.Order(entries.orderWith(numbers)))
        }

    /** Deletes the whole workout, any type. Offline the delete is queued and the detail closes anyway. */
    override fun delete() {
        track {
            when (val deleted = signedIn(deps.onUnauthorized) { deps.api.deleteSession(sessionId) }) {
                is Call.Ok -> {
                    signedIn(deps.onUnauthorized) { deps.mirror.refreshSessions() }
                    mutableState.update { it.copy(deleted = true, changed = true) }
                }
                is Call.Err ->
                    if (deleted.failure.isOffline) {
                        val payload = DeleteSessionPayload(sessionId)
                        deps.queue(OutboxKind.DeleteSession, DeleteSessionPayload.serializer(), payload)
                        mutableState.update { it.copy(deleted = true, changed = true) }
                    } else {
                        mutableState.update { it.copy(failure = deleted.failure) }
                    }
            }
        }
    }

    private suspend fun change(change: SessionChange) =
        send(
            queued =
                queued(
                    OutboxKind.PatchSession,
                    PatchSessionPayload.serializer(),
                    PatchSessionPayload(sessionId, change),
                ),
            local = { it.changed(change) },
        ) { deps.api.updateSession(sessionId, change) }

    /**
     * Builds the patch from the latest stored copy of the set when its turn comes, so an earlier weight edit
     * is not overwritten by a later reps edit. A null patch sends nothing.
     */
    private fun editSet(
        setId: String,
        patchOf: (SetEntry) -> SetPatch?,
    ) = write { session ->
        val set = session.exercises.flatMap { it.warmupSets + it.sets }.firstOrNull { it.id == setId } ?: return@write
        val patch = patchOf(set) ?: return@write
        send(
            queued =
                queued(OutboxKind.PatchSet, PatchSetPayload.serializer(), PatchSetPayload(sessionId, setId, patch)),
            local = { it.withSet(setId, patch) },
        ) { deps.api.updateSet(setId, patch) }
    }

    /** One strength edit in its turn; nothing happens for a bike or swim session or an unknown one. */
    private fun write(block: suspend (StrengthSession) -> Unit) =
        track {
            val session = mutableState.value.strength
            if (session != null) block(session)
        }

    private fun track(block: suspend () -> Unit) {
        pending += 1
        mutableState.update { it.copy(saving = true) }
        viewModelScope.launch {
            writes.withLock { block() }
            pending -= 1
            mutableState.update { it.copy(saving = pending > 0) }
        }
    }

    /**
     * Sends one edit and reads the session again. Offline, or with older edits of this workout still queued,
     * a [queued] row goes to the outbox and [local] shows it; an edit without one fails with the offline
     * message. Any other failure is shown and the session read again.
     */
    private suspend fun send(
        queued: OutboxEntry?,
        local: (StrengthSession) -> StrengthSession,
        call: suspend () -> Unit,
    ) {
        if (hasQueuedEdits()) deps.flush()
        if (hasQueuedEdits()) return keepOffline(queued, local, offlineFailure)
        when (val sent = signedIn(deps.onUnauthorized, call)) {
            is Call.Ok -> {
                mutableState.update { it.copy(changed = true, failure = null) }
                reload()
            }
            is Call.Err ->
                if (sent.failure.isOffline) {
                    keepOffline(queued, local, sent.failure)
                } else {
                    mutableState.update { it.copy(failure = sent.failure) }
                    reload()
                }
        }
    }

    private suspend fun keepOffline(
        queued: OutboxEntry?,
        local: (StrengthSession) -> StrengthSession,
        failure: ApiFailure,
    ) {
        if (queued == null) {
            mutableState.update { it.copy(failure = failure) }
            return
        }
        deps.outbox.enqueue(queued)
        mutableState.update { state ->
            val shown = state.strength?.let { Session.Strength(local(it)) } ?: state.session
            state.copy(session = shown, queued = true, changed = true, failure = null)
        }
    }

    private suspend fun reload() {
        when (val read = signedIn(deps.onUnauthorized) { deps.api.session(sessionId) }) {
            is Call.Ok -> mutableState.update { it.copy(session = read.value, gone = false) }
            is Call.Err ->
                when {
                    read.failure is ApiFailure.NotFound -> mutableState.update { it.copy(session = null, gone = true) }
                    read.failure.isOffline -> Unit
                    else -> mutableState.update { it.copy(failure = it.failure ?: read.failure) }
                }
        }
        val queued = hasQueuedEdits()
        mutableState.update { it.copy(queued = queued) }
    }

    /** Edits of this workout still in the outbox, so a direct write would overtake them. */
    private suspend fun hasQueuedEdits(): Boolean = deps.outbox.pending().any { it.sessionTarget() == sessionId }

    private fun <T> queued(
        kind: OutboxKind,
        serializer: KSerializer<T>,
        payload: T,
    ): OutboxEntry {
        val json = encodeOutboxPayload(serializer, payload)
        return OutboxEntry(LocalId.random(), kind, json, deps.clock(), attempts = 0)
    }

    private fun strengthEntryOf(setId: String): SessionExercise? = mutableState.value.strength?.entryOfSet(setId)

    private companion object {
        val REPS = 1..100
        val WEIGHT = 0.0..500.0
        val HOLD = 5..36_000
        val CARDIO = 30..36_000
        val LEVEL = 0..50
        val RIR = 0..10
        const val RPE_STEP = 0.5
        const val RPE_MIN = 1.0
        const val RPE_MAX = 10.0
        const val DEFAULT_RPE = 8.0
        const val DEFAULT_RIR = 2
        const val CARDIO_STEP = 30
        const val HOLD_STEP = 5
        const val HOLD_START = 30
        const val CARDIO_START = 300
        const val DEFAULT_REPS = 8
        const val WARMUP_REPS = 10
        const val BAR_KG = 20.0
        const val NOTES_MAX = 2000
        val offlineFailure: ApiFailure = ApiFailure.Unavailable(retryAfterSeconds = null)
    }
}

private fun StrengthSession.entryOfSet(setId: String): SessionExercise? =
    exercises.firstOrNull { entry -> (entry.warmupSets + entry.sets).any { it.id == setId } }

/** The workout a queued history edit targets, or null for every other outbox row. */
private fun OutboxEntry.sessionTarget(): String? =
    when (kind) {
        OutboxKind.PatchSession -> decoded(PatchSessionPayload.serializer())?.sessionId
        OutboxKind.PatchSet -> decoded(PatchSetPayload.serializer())?.sessionId
        OutboxKind.DeleteSet -> decoded(DeleteSetPayload.serializer())?.sessionId
        OutboxKind.DeleteSessionExercise -> decoded(DeleteSessionExercisePayload.serializer())?.sessionId
        else -> null
    }

private fun <T> OutboxEntry.decoded(serializer: KSerializer<T>): T? =
    try {
        MakarraJson.decodeFromString(serializer, payloadJson)
    } catch (ignored: SerializationException) {
        null
    }
