package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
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
import dev.stammkneipe.makarra.model.isAvailableAt
import dev.stammkneipe.makarra.model.rankedAt
import dev.stammkneipe.makarra.ui.Dash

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
    val equipmentFreeAvailable = remember(catalog) { catalog.hasEquipmentFreeData }
    val offered = remember(catalog, equipment, filters) { catalog.filteredBy(filters).rankedAt(equipment) }
    val name = query.trim()
    val exactHit = exercises.any { it.hasName(name) }
    val offer = if (create != null && name.isNotEmpty() && !exactHit) CreateOffer(name) { creating = name } else null
    Column(modifier) {
        ExerciseGymSelector()
        ExerciseSearchField(query, onQuery = { query = it })
        ExerciseFilterBar(filters, onFiltersChange = { filters = it }, equipmentFreeAvailable = equipmentFreeAvailable)
        ExerciseRows(
            filterExercises(offered, query),
            onPick,
            Modifier.weight(1f),
            equipment,
            RowExtras(
                onInfo = { info = it },
                create = offer,
                onClearFilters = if (filters.isEmpty) null else ({ filters = ExerciseFilters() }),
            ),
        )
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

@Composable
internal fun ExerciseSearchField(
    query: String,
    onQuery: (String) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        label = { Text(stringResource(R.string.catalog_search)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
internal fun ExerciseRows(
    exercises: List<Exercise>,
    onPick: (Exercise) -> Unit,
    modifier: Modifier = Modifier,
    equipment: List<ExerciseEquipment>? = null,
    extras: RowExtras = RowExtras(),
) {
    val onInfo = extras.onInfo
    val create = extras.create
    val onClearFilters = extras.onClearFilters
    val activeFilters = onClearFilters != null
    if (exercises.isEmpty()) {
        Column(modifier) {
            Text(
                stringResource(if (activeFilters) R.string.catalog_filter_empty else R.string.catalog_empty),
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (onClearFilters != null) {
                TextButton(onClick = onClearFilters, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(stringResource(R.string.catalog_filter_clear))
                }
            }
            if (create != null) CreateRow(create)
        }
        return
    }
    LazyColumn(modifier) {
        items(exercises, key = Exercise::id) { exercise ->
            ExerciseRow(exercise, equipment, onInfo = onInfo, onClick = { onPick(exercise) })
            HorizontalDivider()
        }
        if (create != null) item(key = "create") { CreateRow(create) }
    }
}

/** The optional parts of the rows: the how-to button and the create offer. */
internal class RowExtras(
    val onInfo: ((Exercise) -> Unit)? = null,
    val create: CreateOffer? = null,
    val onClearFilters: (() -> Unit)? = null,
)

/** "„[name]“ als eigene Übung anlegen" and what a tap on it does. */
internal class CreateOffer(
    val name: String,
    val onClick: () -> Unit,
)

/** The offer as the last row of a search without an exact hit. */
@Composable
private fun CreateRow(offer: CreateOffer) {
    ListItem(
        headlineContent = {
            Text(stringResource(R.string.catalog_create_own, offer.name), color = MaterialTheme.colorScheme.primary)
        },
        leadingContent = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = offer.onClick),
    )
}

private val Exercise.hasHowTo: Boolean
    get() = imageCount > 0 || !notes.isNullOrBlank() || !videoUrl.isNullOrBlank()

@Composable
private fun ExerciseRow(
    exercise: Exercise,
    equipment: List<ExerciseEquipment>?,
    onInfo: ((Exercise) -> Unit)?,
    onClick: () -> Unit,
) {
    val own = if (exercise.isOwn) stringResource(R.string.catalog_own_badge) else null
    val unavailable = if (exercise.isAvailableAt(equipment)) null else stringResource(R.string.catalog_unavailable)
    val info = stringResource(R.string.training_info_label, exercise.displayName)
    ListItem(
        headlineContent = { Text(exercise.displayName) },
        supportingContent =
            (listOfNotNull(own, unavailable).takeIf { it.isNotEmpty() })?.let { labels ->
                { Text(labels.joinToString(" · ")) }
            },
        trailingContent =
            (onInfo?.takeIf { exercise.hasHowTo })?.let { open ->
                {
                    IconButton(
                        onClick = { open(exercise) },
                        modifier = Modifier.size(Dash.largeTarget),
                    ) {
                        Icon(painterResource(R.drawable.ic_info), contentDescription = info)
                    }
                }
            },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onClick),
    )
}
