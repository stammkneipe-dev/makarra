package dev.stammkneipe.makarra.ui.tracking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.data.CreateBodyweightPayload
import dev.stammkneipe.makarra.data.DeleteBodyweightPayload
import dev.stammkneipe.makarra.data.PatchBodyweightPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.isOffline
import dev.stammkneipe.makarra.ui.planning.signedIn
import dev.stammkneipe.makarra.widget.WidgetRefresher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The trend window the screen asks for, like iOS. */
internal const val TREND_WEEKS = 26

internal const val MIN_KG = 30.0
internal const val MAX_KG = 300.0

private const val MEASURED_ON_TAKEN = "measured_on_taken"

/** What the weight page can do, so it takes no ViewModel. */
interface WeightActions {
    fun add()

    fun edit(entry: Bodyweight)

    fun delete(entry: Bodyweight)

    fun dismissFailure()
}

sealed interface WeightOutcome {
    data object Saved : WeightOutcome

    /** The server was unreachable; the write is in the outbox and goes out when it answers. */
    data object Queued : WeightOutcome

    /** Outside 30…300 kg; nothing was sent. */
    data object OutOfRange : WeightOutcome

    data class Failed(
        val failure: ApiFailure,
    ) : WeightOutcome
}

/** The weigh-in sheet as typed. [editing] is the id of the row it edits; null is a new weigh-in. */
data class WeightForm(
    val date: CalendarDate,
    val kg: String = "",
    val notes: String = "",
    val editing: String? = null,
    val status: FormStatus = FormStatus.Editing,
)

/**
 * The weight screen (#163). [trend] is the server's answer as sent, or null offline. [entries] are the
 * weigh-ins, from the server or, offline, the mirror. [sheet] is the open form. [failure] is a failed delete.
 */
data class WeightState(
    val trend: TrendResponse? = null,
    val entries: Load<List<Bodyweight>> = Load.Loading,
    val offline: Boolean = false,
    val sheet: WeightForm? = null,
    val failure: ApiFailure? = null,
)

/**
 * Bodyweight (#163). The trend, slope, and window delta are the server's; this never computes them.
 * A create the server refuses with 409 `measured_on_taken` and an id becomes exactly one PATCH of that row.
 * Offline, creates, edits, and deletes go to the outbox, whose flusher does the same 409 rewrite.
 */
class WeightViewModel(
    private val deps: TrackingDeps,
    private val widgets: WidgetRefresher = WidgetRefresher.None,
) : ViewModel() {
    private val api = deps.api
    private val mutableState = MutableStateFlow(WeightState())
    val state: StateFlow<WeightState> = mutableState.asStateFlow()

    suspend fun load() {
        // Queued writes go first, so the server's answer below already holds them.
        deps.flush()
        val trend = signedIn(deps.onUnauthorized) { api.trend(TREND_WEEKS) }
        // The list is the mirror: refreshed from `GET /api/bodyweight` when the server answers.
        val refreshed = signedIn(deps.onUnauthorized) { deps.mirror.refreshBodyweight() }
        val hidden = deps.pending(OutboxKind.DeleteBodyweight, DeleteBodyweightPayload.serializer()).map { it.id }
        val rows = Load.Ready(deps.mirror.bodyweight().filterNot { it.id in hidden })
        val next =
            when (refreshed) {
                is Call.Ok -> WeightState(entries = rows)
                is Call.Err ->
                    if (refreshed.failure.isOffline) {
                        WeightState(entries = rows, offline = true)
                    } else {
                        WeightState(entries = Load.Failed(refreshed.failure))
                    }
            }
        val shown =
            when (trend) {
                is Call.Ok -> trend.value
                is Call.Err -> null
            }
        mutableState.update { next.copy(trend = shown, sheet = it.sheet, failure = it.failure) }
        if (trend is Call.Ok) widgets.weight(trend.value)
    }

    /**
     * `createBodyweight`; on 409 `measured_on_taken` with an id, one `updateBodyweight` of that id, never a
     * second create. A conflict without an id fails. Network trouble queues the write.
     */
    suspend fun save(body: NewBodyweight): WeightOutcome {
        if (body.weightKg !in MIN_KG..MAX_KG) return WeightOutcome.OutOfRange
        return when (val created = signedIn(deps.onUnauthorized) { api.createBodyweight(body) }) {
            is Call.Ok -> WeightOutcome.Saved
            is Call.Err -> {
                val failure = created.failure
                val holder = holderOf(failure)
                when {
                    holder != null -> update(holder, body)
                    failure.isOffline -> {
                        val payload = CreateBodyweightPayload(body)
                        deps.queue(OutboxKind.CreateBodyweight, CreateBodyweightPayload.serializer(), payload)
                        WeightOutcome.Queued
                    }
                    else -> WeightOutcome.Failed(failure)
                }
            }
        }
    }

    /** `updateBodyweight` of [id]; network trouble queues the PATCH. Called once per save, never in a loop. */
    suspend fun update(
        id: String,
        body: NewBodyweight,
    ): WeightOutcome {
        if (body.weightKg !in MIN_KG..MAX_KG) return WeightOutcome.OutOfRange
        return when (val patched = signedIn(deps.onUnauthorized) { api.updateBodyweight(id, body) }) {
            is Call.Ok -> WeightOutcome.Saved
            is Call.Err ->
                if (patched.failure.isOffline) {
                    val payload = PatchBodyweightPayload(id, body)
                    deps.queue(OutboxKind.PatchBodyweight, PatchBodyweightPayload.serializer(), payload)
                    WeightOutcome.Queued
                } else {
                    WeightOutcome.Failed(patched.failure)
                }
        }
    }

    /** `deleteBodyweight`, then a reload. Offline the delete is queued and the row hides until it is sent. */
    suspend fun delete(id: String) {
        when (val deleted = signedIn(deps.onUnauthorized) { api.deleteBodyweight(id) }) {
            is Call.Ok -> load()
            is Call.Err ->
                if (deleted.failure.isOffline) {
                    val payload = DeleteBodyweightPayload(id)
                    deps.queue(OutboxKind.DeleteBodyweight, DeleteBodyweightPayload.serializer(), payload)
                    load()
                } else {
                    mutableState.update { it.copy(failure = deleted.failure) }
                }
        }
    }

    /** Opens the sheet: a new weigh-in for Berlin today, or [entry] to edit. */
    fun open(entry: Bodyweight?) =
        mutableState.update {
            val form =
                entry?.let { row -> WeightForm(row.measuredOn, kgText(row.weightKg), row.notes.orEmpty(), row.id) }
                    ?: WeightForm(deps.today())
            it.copy(sheet = form)
        }

    fun change(change: (WeightForm) -> WeightForm) =
        mutableState.update { state ->
            state.copy(sheet = state.sheet?.let { change(it).copy(status = FormStatus.Editing) })
        }

    fun closeSheet() = mutableState.update { it.copy(sheet = null) }

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    fun startDelete(id: String) {
        viewModelScope.launch { delete(id) }
    }

    /** Reads the sheet and saves it. Outside 30…300 kg never calls the API. */
    fun submit() {
        val form = mutableState.value.sheet
        val kg = form?.let { decimal(it.kg) }?.takeIf { it in MIN_KG..MAX_KG }
        when {
            form == null || form.status == FormStatus.Saving -> Unit
            kg == null -> mutableState.update { it.withStatus(FormStatus.Invalid(R.string.weight_invalid)) }
            else -> {
                mutableState.update { it.withStatus(FormStatus.Saving) }
                val body = NewBodyweight(form.date, kg, notesOf(form.notes))
                viewModelScope.launch {
                    when (val outcome = form.editing?.let { update(it, body) } ?: save(body)) {
                        WeightOutcome.Saved -> {
                            mutableState.update { it.copy(sheet = null) }
                            load()
                        }
                        else -> mutableState.update { it.withStatus(statusOf(outcome)) }
                    }
                }
            }
        }
    }
}

/** The sheet's line for an outcome that keeps it open. */
private fun statusOf(outcome: WeightOutcome): FormStatus =
    when (outcome) {
        WeightOutcome.Saved -> FormStatus.Saved
        WeightOutcome.Queued -> FormStatus.Queued
        WeightOutcome.OutOfRange -> FormStatus.Invalid(R.string.weight_invalid)
        is WeightOutcome.Failed -> FormStatus.Failed(outcome.failure)
    }

private fun WeightState.withStatus(status: FormStatus) = copy(sheet = sheet?.copy(status = status))

/** The id of the weigh-in that holds the day, when a create hit 409 `measured_on_taken`; else null. */
private fun holderOf(failure: ApiFailure): String? =
    when (failure) {
        is ApiFailure.Conflict ->
            failure.body.details
                ?.takeIf { it.reason == MEASURED_ON_TAKEN }
                ?.id
        else -> null
    }

/** `82.5` or `80`, the way the field shows a stored weight. */
internal fun kgText(weightKg: Double): String {
    val whole = weightKg % 1.0 == 0.0
    return if (whole) weightKg.toLong().toString() else weightKg.toString()
}
