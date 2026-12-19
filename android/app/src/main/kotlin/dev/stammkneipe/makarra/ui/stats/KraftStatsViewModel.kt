package dev.stammkneipe.makarra.ui.stats

import androidx.lifecycle.ViewModel
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ExerciseHistory
import dev.stammkneipe.makarra.model.ExerciseProgress
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.MuscleSummary
import dev.stammkneipe.makarra.model.MuscleWeek
import dev.stammkneipe.makarra.model.PersonalBest
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.signedIn
import dev.stammkneipe.makarra.widget.WidgetRefresher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The muscle volume window the Kraft stats ask for (#164). */
internal const val MUSCLE_WEEKS = 8

/** A year of weeks, so the heatmap is a real calendar; the week chart shows the last eight bars. */
internal const val HEATMAP_WEEKS = 52

/**
 * What the stats screen needs from the app graph. [onWeeks] hands each fresh [WeeksResponse] to the Sunday
 * reminder (#165), which must decide offline whether the target is still open.
 */
class StatsDeps(
    val api: MakarraApi,
    val onUnauthorized: suspend () -> Unit,
    val onWeeks: suspend (WeeksResponse) -> Unit = {},
    val widgets: WidgetRefresher = WidgetRefresher.None,
)

/** The three sections of the stats screen; a failed request fails its own section only. */
data class KraftStatsState(
    val weeks: Load<WeeksResponse> = Load.Loading,
    val progression: Load<List<ExerciseProgress>> = Load.Loading,
    val muscles: Load<List<MuscleSummary>> = Load.Loading,
    /** The weeks behind [muscles], for the per-muscle chart (iOS `MuscleVolumeDetail`); empty until loaded. */
    val muscleWeeks: List<MuscleWeek> = emptyList(),
)

/**
 * #164: week counts, progression, and muscle volume as the server computed them (PLAN.md section 1).
 * Nothing here counts sets or multiplies weight by reps; warm-ups are already excluded by the server.
 */
class KraftStatsViewModel(
    private val api: MakarraApi,
    private val onUnauthorized: suspend () -> Unit = {},
    private val onWeeks: suspend (WeeksResponse) -> Unit = {},
    private val widgets: WidgetRefresher = WidgetRefresher.None,
) : ViewModel() {
    private val mutableState = MutableStateFlow(KraftStatsState())
    val state: StateFlow<KraftStatsState> = mutableState.asStateFlow()

    suspend fun load() {
        val weeks = signedIn(onUnauthorized) { api.weeks(HEATMAP_WEEKS) }
        val progression = signedIn(onUnauthorized) { api.progression().exercises }
        val volume = signedIn(onUnauthorized) { api.muscleVolume(MUSCLE_WEEKS) }
        val (muscles, muscleWeeks) =
            when (volume) {
                is Call.Ok -> Load.Ready(volume.value.summary) to volume.value.weeks
                is Call.Err -> Load.Failed(volume.failure) to emptyList()
            }
        mutableState.value = KraftStatsState(weeks.load(), progression.load(), muscles, muscleWeeks)
        if (weeks is Call.Ok) {
            onWeeks(weeks.value)
            widgets.week(weeks.value)
        }
    }
}

/** One exercise's history and personal best. [Gone] is an id the server does not know: back to the list. */
sealed interface ExerciseStatsState {
    data object Loading : ExerciseStatsState

    data class Ready(
        val history: ExerciseHistory,
        val best: PersonalBest,
    ) : ExerciseStatsState

    data class Failed(
        val failure: ApiFailure,
    ) : ExerciseStatsState

    data object Gone : ExerciseStatsState
}

/** Choosing an exercise in the progression list: `history(id)` and `personalBest(id)`. */
class ExerciseStatsViewModel(
    private val exerciseId: String,
    private val api: MakarraApi,
    private val onUnauthorized: suspend () -> Unit = {},
) : ViewModel() {
    private val mutableState = MutableStateFlow<ExerciseStatsState>(ExerciseStatsState.Loading)
    val state: StateFlow<ExerciseStatsState> = mutableState.asStateFlow()

    suspend fun load() {
        val history = signedIn(onUnauthorized) { api.history(exerciseId) }
        val best = signedIn(onUnauthorized) { api.personalBest(exerciseId) }
        mutableState.value =
            when (history) {
                is Call.Err -> failed(history.failure)
                is Call.Ok ->
                    when (best) {
                        is Call.Err -> failed(best.failure)
                        is Call.Ok -> ExerciseStatsState.Ready(history.value, best.value)
                    }
            }
    }

    private fun failed(failure: ApiFailure): ExerciseStatsState =
        if (failure is ApiFailure.NotFound) ExerciseStatsState.Gone else ExerciseStatsState.Failed(failure)
}

private fun <T> Call<T>.load(): Load<T> =
    when (this) {
        is Call.Ok -> Load.Ready(value)
        is Call.Err -> Load.Failed(failure)
    }
