package dev.stammkneipe.makarra.ui.programs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramPatch
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.signedIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * One program. [editable] is false for a built-in program: its definition is the server's, so the screen
 * has no save. [title] and [description] are the form of an own program.
 */
data class ProgramDetailState(
    val program: Load<Program> = Load.Loading,
    val title: String = "",
    val description: String = "",
    val saving: Boolean = false,
    val failure: ApiFailure? = null,
) {
    val editable: Boolean
        get() = program is Load.Ready && !program.value.builtin

    val canSave: Boolean
        get() = editable && !saving && title.isNotBlank() && title.trim().length <= TITLE_MAX

    companion object {
        /** `title` max length of `ProgramPatch` in openapi.json. */
        const val TITLE_MAX = 120
    }
}

class ProgramDetailViewModel(
    private val programId: String,
    private val api: MakarraApi,
    private val locale: () -> String,
    private val onUnauthorized: suspend () -> Unit = {},
) : ViewModel() {
    private val mutableState = MutableStateFlow(ProgramDetailState())
    val state: StateFlow<ProgramDetailState> = mutableState.asStateFlow()

    suspend fun load() {
        when (val read = signedIn(onUnauthorized) { api.program(programId, locale()) }) {
            is Call.Ok -> show(read.value)
            is Call.Err -> mutableState.update { it.copy(program = Load.Failed(read.failure)) }
        }
    }

    fun editTitle(text: String) = mutableState.update { it.copy(title = text.take(ProgramDetailState.TITLE_MAX)) }

    fun editDescription(text: String) = mutableState.update { it.copy(description = text.take(DESCRIPTION_MAX)) }

    /** Own programs only; a built-in one never reaches the API from here. */
    fun save() {
        val current = mutableState.value
        if (!current.canSave) return
        mutableState.update { it.copy(saving = true, failure = null) }
        val patch = ProgramPatch(current.title.trim(), current.description.trim().ifEmpty { null })
        viewModelScope.launch {
            when (val saved = signedIn(onUnauthorized) { api.updateProgram(programId, patch) }) {
                is Call.Ok -> show(saved.value)
                is Call.Err -> mutableState.update { it.copy(saving = false, failure = saved.failure) }
            }
        }
    }

    private fun show(program: Program) =
        mutableState.update {
            it.copy(
                program = Load.Ready(program),
                title = program.title,
                description = program.description.orEmpty(),
                saving = false,
                failure = null,
            )
        }

    private companion object {
        /** `description` max length of `ProgramPatch` in openapi.json. */
        const val DESCRIPTION_MAX = 2000
    }
}

/** What the detail screen can do: edit an own program, and the start flow of [starting]. */
class ProgramDetailActions(
    private val programId: String,
    private val detail: ProgramDetailViewModel,
    private val starting: ProgramStartViewModel,
) {
    fun title(text: String) = detail.editTitle(text)

    fun description(text: String) = detail.editDescription(text)

    fun save() = detail.save()

    fun toggleDay(day: Int) = starting.toggleDay(day)

    fun progressive(on: Boolean) = starting.setProgressive(on)

    fun weight(
        exerciseId: String,
        text: String,
    ) = starting.edit { it.withWeight(exerciseId, text) }

    fun pausesRoutines(on: Boolean) = starting.edit { it.copy(pausesRoutines = on) }

    fun start() = starting.begin(programId)

    fun confirmReplace() = starting.confirmReplace()

    fun dismiss() = starting.dismiss()
}
