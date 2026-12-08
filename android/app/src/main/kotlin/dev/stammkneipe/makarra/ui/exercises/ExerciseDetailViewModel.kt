package dev.stammkneipe.makarra.ui.exercises

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.data.MirrorRepository
import dev.stammkneipe.makarra.model.Exercise
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ExerciseDetailState {
    data object Loading : ExerciseDetailState

    data object Missing : ExerciseDetailState

    data class Shown(
        val exercise: Exercise,
    ) : ExerciseDetailState
}

/** Reads one exercise from the mirror, which holds the full rows with their steps, so detail works offline. */
class ExerciseDetailViewModel(
    private val exerciseId: String,
    private val mirror: MirrorRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow<ExerciseDetailState>(ExerciseDetailState.Loading)
    val state: StateFlow<ExerciseDetailState> = mutableState.asStateFlow()

    init {
        load()
    }

    /** Again after the editor saved this exercise. */
    fun load() {
        viewModelScope.launch {
            val exercise = mirror.exercises().firstOrNull { it.id == exerciseId }
            mutableState.value = exercise?.let(ExerciseDetailState::Shown) ?: ExerciseDetailState.Missing
        }
    }
}
