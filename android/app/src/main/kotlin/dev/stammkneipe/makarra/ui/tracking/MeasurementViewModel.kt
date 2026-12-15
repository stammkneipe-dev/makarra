package dev.stammkneipe.makarra.ui.tracking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Measurement
import dev.stammkneipe.makarra.model.MeasurementApi
import dev.stammkneipe.makarra.model.MeasurementTrend
import dev.stammkneipe.makarra.model.NewMeasurement
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.signedIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The trend window the screen asks for, like bodyweight. */
internal const val MEASUREMENT_TREND_WEEKS = 26

internal const val MEASUREMENT_LIST_LIMIT = 100

/** What `POST /api/measurements` accepts for `value_cm`. */
private const val MIN_CM = 1.0
private const val MAX_CM = 500.0
internal val MEASUREMENT_RANGE = MIN_CM..MAX_CM

/** The measurement sheet as typed. [editing] is the id of the row it edits; null is a new one. */
data class MeasurementForm(
    val date: CalendarDate,
    val kind: String,
    val value: String = "",
    val notes: String = "",
    val editing: String? = null,
    val status: FormStatus = FormStatus.Editing,
)

/**
 * The measurements page (#287). [trend] is one kind's server trend; [entries] is the newest
 * measurements of every kind. [sheet] is the open form, [failure] a failed delete.
 */
data class MeasurementState(
    val kind: String = "waist",
    val trend: MeasurementTrend? = null,
    val entries: Load<List<Measurement>> = Load.Loading,
    val sheet: MeasurementForm? = null,
    val failure: ApiFailure? = null,
)

/** Measurements are online-only: no mirror and no outbox, unlike bodyweight. */
class MeasurementViewModel(
    private val api: MeasurementApi,
    private val today: () -> CalendarDate,
    private val onUnauthorized: suspend () -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow(MeasurementState())
    val state: StateFlow<MeasurementState> = mutableState.asStateFlow()

    suspend fun load() {
        val kind = mutableState.value.kind
        val entries = signedIn(onUnauthorized) { api.measurements(limit = MEASUREMENT_LIST_LIMIT) }
        val trend = signedIn(onUnauthorized) { api.measurementTrend(kind, MEASUREMENT_TREND_WEEKS) }
        mutableState.update { state ->
            state.copy(
                entries =
                    when (entries) {
                        is Call.Ok -> Load.Ready(entries.value)
                        is Call.Err -> Load.Failed(entries.failure)
                    },
                trend =
                    when (trend) {
                        is Call.Ok -> trend.value
                        is Call.Err -> state.trend
                    },
            )
        }
    }

    /** Switches the trend to another kind; the list stays. */
    fun selectKind(kind: String) {
        if (kind == mutableState.value.kind) return
        mutableState.update { it.copy(kind = kind) }
        viewModelScope.launch {
            when (val trend = signedIn(onUnauthorized) { api.measurementTrend(kind, MEASUREMENT_TREND_WEEKS) }) {
                is Call.Ok -> mutableState.update { it.copy(trend = trend.value) }
                is Call.Err -> mutableState.update { it.copy(failure = trend.failure) }
            }
        }
    }

    /** Opens the sheet: a new measurement of the shown kind for Berlin today, or [entry] to edit. */
    fun open(entry: Measurement?) =
        mutableState.update {
            val form =
                entry?.let { row ->
                    MeasurementForm(row.measuredOn, row.kind, measurementText(row.valueCm), row.notes.orEmpty(), row.id)
                } ?: MeasurementForm(today(), it.kind)
            it.copy(sheet = form)
        }

    fun change(change: (MeasurementForm) -> MeasurementForm) =
        mutableState.update { state ->
            state.copy(sheet = state.sheet?.let { change(it).copy(status = FormStatus.Editing) })
        }

    fun closeSheet() = mutableState.update { it.copy(sheet = null) }

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    fun startDelete(id: String) {
        viewModelScope.launch { delete(id) }
    }

    private suspend fun delete(id: String) {
        when (val deleted = signedIn(onUnauthorized) { api.deleteMeasurement(id) }) {
            is Call.Ok -> load()
            is Call.Err -> mutableState.update { it.copy(failure = deleted.failure) }
        }
    }

    /** Reads the sheet and saves it. Outside 1…500 cm never calls the API. */
    fun submit() {
        val form = mutableState.value.sheet
        val value = form?.let { decimal(it.value) }?.takeIf { it in MEASUREMENT_RANGE }
        when {
            form == null || form.status == FormStatus.Saving -> Unit
            value == null ->
                mutableState.update { it.withStatus(FormStatus.Invalid(R.string.measurement_invalid)) }
            else -> {
                mutableState.update { it.withStatus(FormStatus.Saving) }
                val body = NewMeasurement(form.date, form.kind, value, notesOf(form.notes))
                viewModelScope.launch {
                    val result =
                        if (form.editing == null) {
                            signedIn(onUnauthorized) { api.createMeasurement(body) }
                        } else {
                            signedIn(onUnauthorized) { api.updateMeasurement(form.editing, body) }
                        }
                    when (result) {
                        is Call.Ok -> {
                            mutableState.update { it.copy(sheet = null) }
                            load()
                        }
                        is Call.Err ->
                            mutableState.update {
                                it.withStatus(
                                    if (result.failure is ApiFailure.Conflict) {
                                        FormStatus.Invalid(R.string.measurement_taken)
                                    } else {
                                        FormStatus.Failed(result.failure)
                                    },
                                )
                            }
                    }
                }
            }
        }
    }
}

private fun MeasurementState.withStatus(status: FormStatus) = copy(sheet = sheet?.copy(status = status))

/** `84.5` or `84`, the way the field shows a stored value. */
internal fun measurementText(value: Double): String {
    val whole = value % 1.0 == 0.0
    return if (whole) value.toLong().toString() else value.toString()
}
