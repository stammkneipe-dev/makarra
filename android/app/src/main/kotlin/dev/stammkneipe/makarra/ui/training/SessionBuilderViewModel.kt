package dev.stammkneipe.makarra.ui.training

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.BodyMapSelection
import dev.stammkneipe.makarra.model.BodySide
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.SessionProposalEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The session builder's screen state (issue #285). */
data class SessionBuilderState(
    val selection: BodyMapSelection = BodyMapSelection(),
    val proposal: List<SessionProposalEntry> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
) {
    val canLoad: Boolean
        get() = !selection.isEmpty && !loading

    val canStart: Boolean
        get() = proposal.isNotEmpty()

    val exercises: List<Exercise>
        get() = proposal.map { it.exercise }
}

/**
 * Holds the tapped muscles and the server's ranked proposal. The ranking is the Worker's pure
 * `proposeSession` (issue #285); this ViewModel only asks and lets the user remove, add, or swap.
 */
class SessionBuilderViewModel(
    private val propose: suspend (List<Muscle>) -> List<SessionProposalEntry>,
) : ViewModel() {
    private val mutable = MutableStateFlow(SessionBuilderState())
    val state: StateFlow<SessionBuilderState> = mutable.asStateFlow()

    fun toggle(muscle: Muscle) = mutable.update { it.copy(selection = it.selection.toggle(muscle)) }

    fun side(side: BodySide) = mutable.update { it.copy(selection = it.selection.copy(side = side)) }

    fun remove(exerciseId: String) =
        mutable.update { state ->
            state.copy(proposal = state.proposal.filterNot { it.exercise.id == exerciseId })
        }

    /** Swaps in place, so the position the user saw stays. */
    fun replace(
        exerciseId: String,
        exercise: Exercise,
    ) = mutable.update { state ->
        val kept = state.proposal.filterNot { it.exercise.id == exercise.id }
        val index = kept.indexOfFirst { it.exercise.id == exerciseId }
        val entry = SessionProposalEntry(exercise)
        state.copy(
            proposal =
                if (index < 0) {
                    kept + entry
                } else {
                    kept.toMutableList().also { it[index] = entry }
                },
        )
    }

    fun add(exercise: Exercise) =
        mutable.update { state ->
            if (state.proposal.any { it.exercise.id == exercise.id }) {
                state
            } else {
                state.copy(proposal = state.proposal + SessionProposalEntry(exercise))
            }
        }

    fun load() {
        val muscles = mutable.value.selection.ordered
        if (muscles.isEmpty() || mutable.value.loading) return
        mutable.update { it.copy(loading = true, failed = false) }
        viewModelScope.launch {
            runCatching { propose(muscles) }
                .onSuccess { list -> mutable.update { it.copy(proposal = list, loading = false) } }
                .onFailure { mutable.update { it.copy(loading = false, failed = true) } }
        }
    }
}
