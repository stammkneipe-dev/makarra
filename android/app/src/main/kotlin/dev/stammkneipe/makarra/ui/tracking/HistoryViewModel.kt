package dev.stammkneipe.makarra.ui.tracking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.data.DeleteSessionPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.isOffline
import dev.stammkneipe.makarra.ui.planning.signedIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the history screen can do, so it takes no ViewModel. */
interface HistoryActions {
    fun select(filter: WorkoutType?)

    fun open(session: Session)

    fun delete(session: Session)

    fun dismissFailure()
}

/** The page `GET /api/sessions` returns for the history. */
internal const val HISTORY_PAGE = 50

/**
 * The history (#162): [filter] is the chip (null is all), [sessions] what the list shows. [offline] means the
 * rows are the mirror because the server did not answer. [failure] is a failed delete, shown once.
 */
data class HistoryState(
    val filter: WorkoutType? = null,
    val sessions: Load<List<Session>> = Load.Loading,
    val offline: Boolean = false,
    val failure: ApiFailure? = null,
)

/**
 * Sessions of every type, newest first. Each read asks the server with `include=swim` always, so the swim and
 * the all chip both list swims. When the server is unreachable the list is the mirror, filtered by the chip.
 * Delete goes to the server; offline it is queued in the outbox and the row hides until it is sent.
 */
class HistoryViewModel(
    private val deps: TrackingDeps,
    filter: WorkoutType? = null,
) : ViewModel() {
    private val mutableState = MutableStateFlow(HistoryState(filter))
    val state: StateFlow<HistoryState> = mutableState.asStateFlow()

    suspend fun load() {
        // Queued deletes go first, so the server's list below no longer holds them.
        deps.flush()
        val filter = mutableState.value.filter
        val read =
            signedIn(deps.onUnauthorized) {
                deps.api.sessions(type = filter, includeSwim = true, limit = HISTORY_PAGE, before = null)
            }
        val hidden = queuedDeletes()
        val next =
            when (read) {
                is Call.Ok -> HistoryState(filter, Load.Ready(read.value.visible(hidden)))
                is Call.Err ->
                    if (read.failure.isOffline) {
                        val mirrored = deps.mirror.sessions().filter { filter == null || it.type == filter }
                        HistoryState(filter, Load.Ready(mirrored.visible(hidden)), offline = true)
                    } else {
                        HistoryState(filter, Load.Failed(read.failure))
                    }
            }
        // A chip tapped while this read ran wins; its own read sets the list.
        mutableState.update { if (it.filter == filter) next.copy(failure = it.failure) else it }
    }

    fun select(filter: WorkoutType?) {
        if (filter == mutableState.value.filter) return
        mutableState.update { it.copy(filter = filter, sessions = Load.Loading) }
        viewModelScope.launch { load() }
    }

    /** Deletes [session]; the row leaves the list once the server or the outbox has it. */
    fun delete(session: Session) {
        viewModelScope.launch { remove(session) }
    }

    suspend fun remove(session: Session) {
        when (val deleted = signedIn(deps.onUnauthorized) { deps.api.deleteSession(session.id) }) {
            is Call.Ok -> {
                hide(session.id)
                signedIn(deps.onUnauthorized) { deps.mirror.refreshSessions() }
            }
            is Call.Err ->
                if (deleted.failure.isOffline) {
                    val payload = DeleteSessionPayload(session.id)
                    deps.queue(OutboxKind.DeleteSession, DeleteSessionPayload.serializer(), payload)
                    hide(session.id)
                } else {
                    mutableState.update { it.copy(failure = deleted.failure) }
                }
        }
    }

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    private fun hide(id: String) =
        mutableState.update { state ->
            val sessions = state.sessions
            if (sessions is Load.Ready) {
                state.copy(sessions = Load.Ready(sessions.value.filterNot { it.id == id }))
            } else {
                state
            }
        }

    private suspend fun queuedDeletes(): Set<String> =
        deps.pending(OutboxKind.DeleteSession, DeleteSessionPayload.serializer()).map { it.id }.toSet()

    private fun List<Session>.visible(hidden: Set<String>) = filterNot { it.id in hidden }
}
