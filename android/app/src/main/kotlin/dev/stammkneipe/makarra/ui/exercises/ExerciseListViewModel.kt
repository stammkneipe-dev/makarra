package dev.stammkneipe.makarra.ui.exercises

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.data.MirrorRepository
import dev.stammkneipe.makarra.model.Exercise
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** #154. [exercises] is the whole mirror; [visible] is what the search shows. */
data class ExerciseListState(
    val query: String,
    val exercises: List<Exercise>,
    val refreshing: Boolean,
    val failure: CatalogFailure? = null,
) {
    val visible: List<Exercise>
        get() = filterExercises(exercises, query)
}

/**
 * The catalog list (#154 step 1). Opening it refreshes the mirror and then reads it; a failed refresh keeps the
 * last mirrored rows and sets [ExerciseListState.failure]. The list reads only the mirror, so it works offline.
 */
class ExerciseListViewModel(
    private val mirror: MirrorRepository,
    private val gymQuery: () -> String? = { null },
    private val onUnauthorized: suspend () -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ExerciseListState("", emptyList(), refreshing = false))
    val state: StateFlow<ExerciseListState> = mutableState.asStateFlow()

    init {
        refresh()
    }

    fun search(query: String) = mutableState.update { it.copy(query = query) }

    /** Reads the mirror again without a call, e.g. back from the editor. A running refresh reads it anyway. */
    fun reload() {
        if (mutableState.value.refreshing) return
        viewModelScope.launch {
            val rows = mirror.exercises()
            mutableState.update { it.copy(exercises = rows) }
        }
    }

    fun refresh() {
        if (mutableState.value.refreshing) return
        mutableState.update { it.copy(refreshing = true, failure = null) }
        viewModelScope.launch {
            val failure =
                when (val refreshed = attempt(onUnauthorized) { mirror.refreshExercises(gymQuery()) }) {
                    is Attempt.Done -> null
                    is Attempt.Failed -> refreshed.failure
                }
            val rows = mirror.exercises()
            mutableState.update { it.copy(exercises = rows, refreshing = false, failure = failure) }
        }
    }
}

/** What the list screen can ask for. */
class ExerciseListActions(
    val onQuery: (String) -> Unit,
    val onRefresh: () -> Unit,
    val onOpen: (Exercise) -> Unit,
    val onNew: () -> Unit,
)
