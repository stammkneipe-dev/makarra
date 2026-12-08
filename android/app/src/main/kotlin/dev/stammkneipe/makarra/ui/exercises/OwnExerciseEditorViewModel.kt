package dev.stammkneipe.makarra.ui.exercises

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.data.MirrorRepository
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExercisePatch
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.MuscleRole
import dev.stammkneipe.makarra.model.OwnExerciseKind
import dev.stammkneipe.makarra.model.OwnExerciseWrite
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the editor stands. [Failed] keeps the form open (#154 step 4). */
sealed interface EditorStatus {
    data object Editing : EditorStatus

    data object Saving : EditorStatus

    data class Failed(
        val failure: CatalogFailure,
    ) : EditorStatus

    data class Saved(
        val exercise: Exercise,
    ) : EditorStatus
}

/** Strength or cardio; bike is not an own-exercise kind the app offers. */
enum class EditorKind {
    Strength,
    Cardio,
}

/**
 * The form of one own exercise. [editingId] is null for a new one; an existing one keeps its kind.
 * Strength needs its primary [muscle] (ADR-011), so [write] is null until one is chosen.
 */
data class OwnExerciseEditorState(
    val editingId: String?,
    val name: String,
    val kind: EditorKind,
    val muscle: Muscle?,
    val measure: ExerciseMeasure,
    val equipment: ExerciseEquipment?,
    val notes: String,
    val status: EditorStatus,
) {
    val write: OwnExerciseWrite?
        get() {
            val trimmed = name.trim()
            if (trimmed.isEmpty() || trimmed.length > NAME_MAX) return null
            val chosen =
                when (kind) {
                    EditorKind.Strength -> OwnExerciseKind.Strength(muscle ?: return null, measure)
                    EditorKind.Cardio -> OwnExerciseKind.Cardio
                }
            return OwnExerciseWrite(trimmed, chosen, equipment, notes.trim().ifEmpty { null })
        }

    val canSave: Boolean
        get() = write != null && status != EditorStatus.Saving

    companion object {
        /** `name` max length in openapi.json. */
        const val NAME_MAX = 80

        fun create(): OwnExerciseEditorState =
            OwnExerciseEditorState(
                editingId = null,
                name = "",
                kind = EditorKind.Strength,
                muscle = null,
                measure = ExerciseMeasure.Reps,
                equipment = null,
                notes = "",
                status = EditorStatus.Editing,
            )

        fun edit(exercise: Exercise): OwnExerciseEditorState =
            OwnExerciseEditorState(
                editingId = exercise.id,
                name = exercise.name,
                kind = if (exercise.kind == ExerciseKind.Cardio) EditorKind.Cardio else EditorKind.Strength,
                muscle = exercise.muscles.firstOrNull { it.role == MuscleRole.Primary }?.muscle,
                measure = exercise.measure,
                equipment = exercise.equipment,
                notes = exercise.notes.orEmpty(),
                status = EditorStatus.Editing,
            )
    }
}

/**
 * Creates (`POST`) or edits (`PATCH`) an own exercise. A failure, a 409 `own_name` / `catalog_name` included,
 * shows the server message and stays in [EditorStatus.Failed]; only a success is [EditorStatus.Saved]. After a
 * save the mirror is refreshed, best effort, so the list shows the row.
 */
class OwnExerciseEditorViewModel(
    initial: OwnExerciseEditorState,
    private val api: MakarraApi,
    private val mirror: MirrorRepository,
    private val onUnauthorized: suspend () -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow(initial)
    val state: StateFlow<OwnExerciseEditorState> = mutableState.asStateFlow()

    fun edit(change: (OwnExerciseEditorState) -> OwnExerciseEditorState) =
        mutableState.update { current -> change(current).copy(status = EditorStatus.Editing) }

    fun save() {
        val current = mutableState.value
        val write = current.write ?: return
        if (!current.canSave) return
        mutableState.update { it.copy(status = EditorStatus.Saving) }
        viewModelScope.launch {
            val id = current.editingId
            val saved =
                attempt(onUnauthorized) {
                    if (id == null) api.createExercise(write) else api.updateExercise(id, ExercisePatch.Details(write))
                }
            val status =
                when (saved) {
                    is Attempt.Done -> {
                        refreshMirror()
                        EditorStatus.Saved(saved.value)
                    }
                    is Attempt.Failed -> EditorStatus.Failed(saved.failure)
                }
            mutableState.update { it.copy(status = status) }
        }
    }

    private suspend fun refreshMirror() {
        try {
            mirror.refreshExercises()
        } catch (ignored: ApiFailure) {
            // The save went through; the list refreshes again when it opens.
        }
    }
}
