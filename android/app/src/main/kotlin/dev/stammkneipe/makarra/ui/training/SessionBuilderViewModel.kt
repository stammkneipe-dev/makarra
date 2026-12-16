package dev.stammkneipe.makarra.ui.training

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.BodyMapSelection
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.SessionProposalEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class BuilderStep { Select, Loading, Failed, Review }

data class SessionBuilderState(
    val selection: BodyMapSelection = BodyMapSelection(),
    val proposal: List<SessionProposalEntry> = emptyList(),
    val step: BuilderStep = BuilderStep.Select,
    val proposedFor: BodyMapSelection? = null,
) {
    val loading: Boolean get() = step == BuilderStep.Loading
    val failed: Boolean get() = step == BuilderStep.Failed

    val canLoad: Boolean
        get() = !selection.isEmpty && !loading

    val canStart: Boolean
        get() = step == BuilderStep.Review && proposal.isNotEmpty()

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

    fun toggle(muscle: Muscle) =
        mutable.update {
            if (it.loading) it else it.copy(selection = it.selection.toggle(muscle), step = BuilderStep.Select)
        }

    fun editSelection() = mutable.update { it.copy(step = BuilderStep.Select) }

    fun remove(exerciseId: String) =
        mutable.update { state ->
            state.copy(proposal = state.proposal.filterNot { it.exercise.id == exerciseId })
        }

    /** Swaps in place, so the position the user saw stays. */
    fun replace(
        exerciseId: String,
        exercise: Exercise,
    ) = mutable.update { state ->
        if (exerciseId == exercise.id) return@update state
        val kept = state.proposal.filterNot { it.exercise.id == exercise.id }.toMutableList()
        val index = kept.indexOfFirst { it.exercise.id == exerciseId }
        if (index < 0) return@update state
        kept[index] = SessionProposalEntry(exercise)
        state.copy(proposal = kept)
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
        val current = mutable.value
        if (!current.canLoad) return
        if (current.proposedFor == current.selection) {
            mutable.update { it.copy(step = BuilderStep.Review) }
            return
        }
        mutable.update { it.copy(step = BuilderStep.Loading) }
        viewModelScope.launch {
            runCatching { propose(current.selection.ordered) }
                .onSuccess { list ->
                    mutable.update {
                        it.copy(proposal = list, proposedFor = current.selection, step = BuilderStep.Review)
                    }
                }.onFailure { mutable.update { it.copy(step = BuilderStep.Failed) } }
        }
    }
}
