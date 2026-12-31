package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseFilters
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.filteredBy
import dev.stammkneipe.makarra.model.hasEquipmentFreeData
import dev.stammkneipe.makarra.model.rankedAt

/** The active gym's equipment (#291); null means no preference. Provided once at the app root. */
val LocalGymEquipment = staticCompositionLocalOf<List<ExerciseEquipment>?> { null }

/**
 * Shared gym state for the pickers, swap sheet and catalog (#291, #363). Null outside the app tree.
 * [activeGymId] is null for "Keine Präferenz" (or no saved gym); [activate] switches through GymStore.
 */
class GymScopeState(
    val active: Boolean,
    val onlyMine: Boolean,
    val toggle: () -> Unit,
    val selection: GymSelection = GymSelection(),
)

/** #363: shared gym list and switch actions, apart from the old "Nur mein Gym" scope fields. */
data class GymSelection(
    val gyms: List<Gym> = emptyList(),
    val activeGymId: String? = null,
    val switching: Boolean = false,
    val failure: ApiFailure? = null,
    val activate: (String) -> Unit = {},
    val clearPreference: () -> Unit = {},
)

val LocalGymScope = staticCompositionLocalOf<GymScopeState?> { null }

/**
 * The reusable exercise picker: a search field over the shown, English and German names and the matching rows.
 * Archived own exercises are left out; nothing else is. A caller that must not offer bike filters [exercises] itself.
 * Exercises the active gym has no equipment for stay listed, marked, and after the available ones.
 *
 * With [create], a search without an exact hit offers "„x“ als eigene Übung anlegen" as the last row, like iOS
 * `ExercisePicker`: the editor opens with the query as name, and the saved exercise is picked.
 */
@Composable
fun ExercisePicker(
    exercises: List<Exercise>,
    onPick: (Exercise) -> Unit,
    modifier: Modifier = Modifier,
    create: CatalogDeps? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filters by remember { mutableStateOf(ExerciseFilters()) }
    var info by remember { mutableStateOf<Exercise?>(null) }
    var creating by rememberSaveable { mutableStateOf<String?>(null) }
    val equipment = LocalGymEquipment.current
    val catalog = remember(exercises) { pickable(exercises) }
    val offered = remember(catalog, equipment, filters) { catalog.filteredBy(filters).rankedAt(equipment) }
    val name = query.trim()
    val exactHit = exercises.any { it.hasName(name) }
    val offer = if (create != null && name.isNotEmpty() && !exactHit) CreateOffer(name) { creating = name } else null
    ExerciseRows(
        exercises = filterExercises(offered, query),
        onPick = onPick,
        modifier = modifier.imePadding(),
        extras =
            RowExtras(
                onInfo = { info = it },
                create = offer,
                emptyLabel = if (filters.isEmpty) R.string.catalog_empty else R.string.catalog_filter_empty,
            ),
    ) {
        ExerciseSearchPanel(query, onQuery = { query = it })
        ExerciseFilterBar(filters, { filters = it }, remember(catalog) { catalog.hasEquipmentFreeData })
    }
    info?.let { exercise -> ExerciseInfoDialog(exercise = exercise, loading = false, onDismiss = { info = null }) }
    val newName = creating
    if (create != null && newName != null) {
        CreateOwnExerciseDialog(newName, create, onSaved = { exercise ->
            creating = null
            onPick(exercise)
        }) { creating = null }
    }
}

/** The own-exercise editor over the picker, started on [name]; a saved exercise goes to [onSaved]. */
@Composable
private fun CreateOwnExerciseDialog(
    name: String,
    deps: CatalogDeps,
    onSaved: (Exercise) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val model =
                viewModel(key = "picker-create-$name") {
                    OwnExerciseEditorViewModel(
                        OwnExerciseEditorState.create().copy(name = name.take(OwnExerciseEditorState.NAME_MAX)),
                        deps.api,
                        deps.mirror,
                        deps.onUnauthorized,
                    )
                }
            val state by model.state.collectAsStateWithLifecycle()
            val status = state.status
            LaunchedEffect(status) { if (status is EditorStatus.Saved) onSaved(status.exercise) }
            OwnExerciseEditor(state = state, onChange = model::edit, onSave = model::save, onBack = onDismiss)
        }
    }
}
