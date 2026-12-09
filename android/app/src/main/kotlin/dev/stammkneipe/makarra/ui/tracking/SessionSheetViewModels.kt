package dev.stammkneipe.makarra.ui.tracking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewSwimSession
import dev.stammkneipe.makarra.model.appRequestId
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.signedIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What one POST of a bike or swim came to. A replayed create is [Saved]. */
sealed interface SaveOutcome {
    data object Saved : SaveOutcome

    data class Failed(
        val failure: ApiFailure,
    ) : SaveOutcome
}

/** A bike or swim sheet: the form, the one `client_request_id` of this sheet, and where saving is. */
data class SheetState<F>(
    val form: F,
    val requestId: String,
    val status: FormStatus = FormStatus.Editing,
)

/**
 * The shared part of the bike and swim sheets (#162). [requestId] is made once, when the sheet opens, and
 * every save of this sheet reuses it, so a retry after a network error is a replay, not a second session.
 * A form that does not read into a body never calls the API.
 */
abstract class SessionSheetViewModel<F, B>(
    initial: F,
    requestId: String,
    private val refresh: suspend () -> Unit,
    private val onUnauthorized: suspend () -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow(SheetState(initial, requestId))
    val state: StateFlow<SheetState<F>> = mutableState.asStateFlow()

    protected abstract fun parse(
        form: F,
        requestId: String,
    ): Parsed<B>

    protected abstract suspend fun post(body: B)

    fun edit(change: (F) -> F) = mutableState.update { it.copy(form = change(it.form), status = FormStatus.Editing) }

    /** Reads the form and saves it; a second tap while saving is ignored. */
    fun submit() {
        val current = mutableState.value
        if (current.status == FormStatus.Saving || current.status == FormStatus.Saved) return
        when (val parsed = parse(current.form, current.requestId)) {
            is Parsed.Invalid -> mutableState.update { it.copy(status = FormStatus.Invalid(parsed.reason)) }
            is Parsed.Ok -> {
                mutableState.update { it.copy(status = FormStatus.Saving) }
                viewModelScope.launch {
                    val status =
                        when (val outcome = save(parsed.value)) {
                            SaveOutcome.Saved -> FormStatus.Saved
                            is SaveOutcome.Failed -> FormStatus.Failed(outcome.failure)
                        }
                    mutableState.update { it.copy(status = status) }
                }
            }
        }
    }

    /** One POST; success, a replay included, refreshes the mirror (best effort). */
    suspend fun save(body: B): SaveOutcome =
        when (val posted = signedIn(onUnauthorized) { post(body) }) {
            is Call.Ok -> {
                // The session is saved; a failed refresh only leaves the mirror one write behind.
                signedIn(onUnauthorized) { refresh() }
                SaveOutcome.Saved
            }
            is Call.Err -> SaveOutcome.Failed(posted.failure)
        }
}

class BikeViewModel(
    private val api: MakarraApi,
    today: CalendarDate,
    refresh: suspend () -> Unit = {},
    onUnauthorized: suspend () -> Unit = {},
    requestId: String = appRequestId(),
) : SessionSheetViewModel<BikeForm, NewBikeSession>(BikeForm(today), requestId, refresh, onUnauthorized) {
    override fun parse(
        form: BikeForm,
        requestId: String,
    ): Parsed<NewBikeSession> = form.toBody(requestId)

    override suspend fun post(body: NewBikeSession) {
        api.createBike(body)
    }
}

class SwimViewModel(
    private val api: MakarraApi,
    today: CalendarDate,
    refresh: suspend () -> Unit = {},
    onUnauthorized: suspend () -> Unit = {},
    requestId: String = appRequestId(),
) : SessionSheetViewModel<SwimForm, NewSwimSession>(SwimForm(today), requestId, refresh, onUnauthorized) {
    override fun parse(
        form: SwimForm,
        requestId: String,
    ): Parsed<NewSwimSession> = form.toBody(requestId)

    override suspend fun post(body: NewSwimSession) {
        api.createSwim(body)
    }
}
