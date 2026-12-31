package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseFilters
import dev.stammkneipe.makarra.model.ExerciseMode
import dev.stammkneipe.makarra.model.MuscleRole
import dev.stammkneipe.makarra.model.canSwapWith
import dev.stammkneipe.makarra.model.exerciseMode
import dev.stammkneipe.makarra.model.hasEquipmentFreeData
import dev.stammkneipe.makarra.model.isAvailableAt
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.ExerciseFilterBar
import dev.stammkneipe.makarra.ui.exercises.ExerciseGymSelector
import dev.stammkneipe.makarra.ui.exercises.ExerciseSearchField
import dev.stammkneipe.makarra.ui.exercises.LocalGymEquipment
import dev.stammkneipe.makarra.ui.exercises.LocalGymScope
import dev.stammkneipe.makarra.ui.exercises.label

/**
 * Issue #276: "Übung tauschen" lists the server's ranked suggestions for this exercise, the cached
 * catalog filtered by primary muscle when the request fails offline, and the whole catalog while
 * searching. Picking a compatible one edits this workout's draft; an incompatible hit can be added
 * as a new exercise through [onAddNew] instead, which keeps the old entry and its sets.
 */
@Composable
internal fun SwapExerciseDialog(
    exercise: DraftExercise,
    actions: SwapActions,
    onDismiss: () -> Unit,
    loadExercises: suspend () -> List<Exercise>,
    loadSimilar: suspend (String) -> List<Exercise>,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.swap_title)) },
        text = {
            SwapExerciseContent(
                exercise = exercise,
                actions = actions,
                loadExercises = loadExercises,
                loadSimilar = loadSimilar,
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.training_cancel)) }
        },
    )
}

/** What a swap row can do: swap a compatible exercise, or add an incompatible hit as a new one. */
internal class SwapActions(
    val pick: (Exercise) -> Unit,
    val addNew: ((Exercise) -> Unit)? = null,
)

private class SwapReload(
    val catalog: List<Exercise>,
    val suggestions: List<Exercise>?,
    val offline: Boolean,
)

private suspend fun loadSwap(
    exerciseId: String,
    loadExercises: suspend () -> List<Exercise>,
    loadSimilar: suspend (String) -> List<Exercise>,
    currentCatalog: List<Exercise>,
): SwapReload {
    val catalog = runCatching { loadExercises() }.getOrElse { currentCatalog }
    return runCatching { loadSimilar(exerciseId) }.fold(
        onSuccess = { SwapReload(catalog, it, offline = false) },
        onFailure = { SwapReload(catalog, null, offline = true) },
    )
}

/** The sheet's body, apart from the dialog so a Robolectric test can drive it. */
@Composable
internal fun SwapExerciseContent(
    exercise: DraftExercise,
    actions: SwapActions,
    loadExercises: suspend () -> List<Exercise>,
    loadSimilar: suspend (String) -> List<Exercise>,
) {
    var catalog by remember { mutableStateOf(emptyList<Exercise>()) }
    var suggestions by remember { mutableStateOf<List<Exercise>?>(null) }
    var offline by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filters by remember { mutableStateOf(ExerciseFilters()) }
    var requestToken by remember { mutableIntStateOf(0) }
    val gymKey = LocalGymScope.current?.selection?.activeGymId ?: "none"
    LaunchedEffect(exercise.exerciseId, gymKey) {
        val token = ++requestToken
        offline = false
        val reload = loadSwap(exercise.exerciseId, loadExercises, loadSimilar, catalog)
        if (token != requestToken) return@LaunchedEffect
        catalog = reload.catalog
        suggestions = reload.suggestions
        offline = reload.offline
    }
    val current = catalog.firstOrNull { it.id == exercise.exerciseId }
    val fallback = remember(catalog, current) { samePrimary(catalog, current) }
    val offered = remember(catalog) { catalog.filter { it.archivedAt == null } }
    val equipment = LocalGymEquipment.current
    val swapCatalog =
        remember(offered, suggestions, fallback, exercise) {
            SwapCatalog(offered, suggestions ?: fallback, exercise)
        }
    val shown = swapCatalog.shown(query, filters, equipment, actions.addNew)
    val equipmentFreeAvailable = remember(catalog) { catalog.hasEquipmentFreeData }
    LazyColumn(Modifier.heightIn(max = 540.dp)) {
        item {
            Column {
                ExerciseGymSelector()
                SwapControls(query, { query = it }, filters, { filters = it }, equipmentFreeAvailable)
                if (offline) {
                    Text(stringResource(R.string.swap_offline), style = MaterialTheme.typography.bodySmall)
                }
                if (shown.isEmpty()) SwapEmpty(query, filters)
            }
        }
        items(shown, key = { it.id }) { candidate ->
            if (candidate.canSwapWith(exercise)) {
                CandidateRow(candidate, equipment, actions.pick)
            } else if (actions.addNew != null) {
                AddAsNewRow(candidate, equipment, actions.addNew)
            }
        }
    }
}

@Composable
private fun SwapControls(
    query: String,
    onQuery: (String) -> Unit,
    filters: ExerciseFilters,
    onFiltersChange: (ExerciseFilters) -> Unit,
    equipmentFreeAvailable: Boolean,
) {
    ExerciseSearchField(query, onQuery, R.string.swap_search)
    ExerciseFilterBar(filters, onFiltersChange, equipmentFreeAvailable)
}

@Composable
private fun SwapEmpty(
    query: String,
    filters: ExerciseFilters,
) {
    Text(
        stringResource(
            when {
                !filters.isEmpty -> R.string.catalog_filter_empty
                query.isBlank() -> R.string.swap_empty
                else -> R.string.catalog_empty
            },
        ),
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun CandidateRow(
    candidate: Exercise,
    equipment: List<ExerciseEquipment>?,
    onPick: (Exercise) -> Unit,
) {
    val caption = candidate.caption()
    val unavailable = if (candidate.isAvailableAt(equipment)) null else stringResource(R.string.catalog_unavailable)
    val full = listOfNotNull(caption, unavailable).joinToString(" · ")
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dash.largeTarget)
            .clickable(role = Role.Button, onClick = { onPick(candidate) })
            .padding(vertical = Dash.gap),
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
    ) {
        Text(
            candidate.displayName,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(full, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = dashColors().hairline)
}

/**
 * A search hit that cannot take over this entry's sets (another measure or a cardio exercise).
 * Tapping adds it as a separate exercise; the old one and its sets stay untouched.
 */
@Composable
private fun AddAsNewRow(
    candidate: Exercise,
    equipment: List<ExerciseEquipment>?,
    onAdd: (Exercise) -> Unit,
) {
    val reason = stringResource(candidate.addAsNewReason())
    val unavailable = if (candidate.isAvailableAt(equipment)) null else stringResource(R.string.catalog_unavailable)
    val full = listOfNotNull(reason, unavailable).joinToString(" · ")
    ListItem(
        headlineContent = { Text(candidate.displayName) },
        supportingContent = { Text(full) },
        leadingContent = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { onAdd(candidate) },
    )
}

/** Why [this] cannot be swapped in, worded as the offer to add it instead. Bike never gets here. */
private fun Exercise.addAsNewReason(): Int =
    when (exerciseMode()) {
        ExerciseMode.Time -> R.string.swap_add_time
        ExerciseMode.Cardio -> R.string.swap_add_cardio
        ExerciseMode.Reps, ExerciseMode.Bike -> R.string.swap_add_reps
    }

@Composable
private fun Exercise.caption(): String {
    val muscle =
        muscles
            .firstOrNull { it.role == MuscleRole.Primary }
            ?.muscle
            ?.let { stringResource(it.label()) }
            ?: muscleGroup
    val equipment = equipment?.let { stringResource(it.label()) }
    return if (equipment == null) muscle else muscle + " · " + equipment
}
