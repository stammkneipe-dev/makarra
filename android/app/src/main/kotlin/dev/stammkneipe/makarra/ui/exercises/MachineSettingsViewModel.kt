package dev.stammkneipe.makarra.ui.exercises

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.model.ExerciseSettings
import dev.stammkneipe.makarra.model.MakarraApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One editable row. The [key] is local, so Compose keeps focus while labels change. */
data class SettingRow(
    val key: Int,
    val label: String,
    val value: String,
)

sealed interface SettingsStatus {
    data object Loading : SettingsStatus

    data object Editing : SettingsStatus

    data object Saving : SettingsStatus

    data object Saved : SettingsStatus

    data class Failed(
        val failure: CatalogFailure,
    ) : SettingsStatus
}

/**
 * The machine settings of one exercise (#154 step 5): at most [MAX_ROWS] rows. [settings] is null while a row is
 * blank, too long, or a label repeats (case-insensitive, as the server checks), so nothing invalid is sent.
 */
data class MachineSettingsState(
    val rows: List<SettingRow>,
    val status: SettingsStatus,
) {
    val canAdd: Boolean
        get() = rows.size < MAX_ROWS

    val settings: List<ExerciseSetting>?
        get() {
            val trimmed = rows.map { ExerciseSetting(it.label.trim(), it.value.trim()) }
            val valid = trimmed.all { it.label.length in 1..TEXT_MAX && it.value.length in 1..TEXT_MAX }
            val unique = trimmed.map { it.label.lowercase() }.toSet().size == trimmed.size
            return trimmed.takeIf { valid && unique && trimmed.size <= MAX_ROWS }
        }

    val canSave: Boolean
        get() = settings != null && status != SettingsStatus.Saving && status != SettingsStatus.Loading

    companion object {
        /** `settings.maxItems` in openapi.json, `SETTINGS_MAX` in src/exercise-schemas.ts. */
        const val MAX_ROWS = 5

        /** `ExerciseSetting.label` / `value` max length. */
        const val TEXT_MAX = 24
    }
}

/** Loads with `GET …/settings`; [save] sends the whole list with `PUT`, which replaces what the server has. */
class MachineSettingsViewModel(
    private val exerciseId: String,
    private val api: MakarraApi,
    private val onUnauthorized: suspend () -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow(MachineSettingsState(emptyList(), SettingsStatus.Loading))
    val state: StateFlow<MachineSettingsState> = mutableState.asStateFlow()
    private var nextKey = 0

    init {
        viewModelScope.launch {
            applyReply(attempt(onUnauthorized) { api.exerciseSettings(exerciseId) }, SettingsStatus.Editing)
        }
    }

    /** A sixth row is refused here, before any call. Returns whether a row was added. */
    fun add(): Boolean {
        if (!mutableState.value.canAdd) return false
        mutableState.update { it.copy(rows = it.rows + row("", ""), status = SettingsStatus.Editing) }
        return true
    }

    fun change(
        key: Int,
        label: String,
        value: String,
    ) = mutableState.update { state ->
        state.copy(
            rows = state.rows.map { if (it.key == key) it.copy(label = label, value = value) else it },
            status = SettingsStatus.Editing,
        )
    }

    fun remove(key: Int) =
        mutableState.update { state ->
            state.copy(rows = state.rows.filterNot { it.key == key }, status = SettingsStatus.Editing)
        }

    fun save() {
        val current = mutableState.value
        val settings = current.settings ?: return
        if (!current.canSave) return
        mutableState.update { it.copy(status = SettingsStatus.Saving) }
        viewModelScope.launch {
            applyReply(attempt(onUnauthorized) { api.putExerciseSettings(exerciseId, settings) }, SettingsStatus.Saved)
        }
    }

    /** The server's list wins: after a load or a PUT the rows are what it stored. */
    private fun applyReply(
        reply: Attempt<ExerciseSettings>,
        success: SettingsStatus,
    ) = mutableState.update { state ->
        when (reply) {
            is Attempt.Done -> state.copy(rows = reply.value.settings.map { row(it.label, it.value) }, status = success)
            is Attempt.Failed -> state.copy(status = SettingsStatus.Failed(reply.failure))
        }
    }

    private fun row(
        label: String,
        value: String,
    ) = SettingRow(nextKey++, label, value)
}

/** What the live workout needs to open the machine settings editor for one exercise. */
class MachineSettingsDeps(
    val api: MakarraApi,
    val onUnauthorized: suspend () -> Unit,
)

/** What the settings screen can ask for. */
class SettingsActions(
    val onAdd: () -> Unit,
    val onChange: (key: Int, label: String, value: String) -> Unit,
    val onRemove: (key: Int) -> Unit,
    val onSave: () -> Unit,
)
