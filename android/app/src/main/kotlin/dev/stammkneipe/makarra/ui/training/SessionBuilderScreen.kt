package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.MuscleRole
import dev.stammkneipe.makarra.model.SessionProposalEntry
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.ExercisePicker
import dev.stammkneipe.makarra.ui.exercises.label

/** What the exercise dialog is for: swapping one row or adding one. */
private sealed interface PickTarget {
    data class Swap(
        val exerciseId: String,
    ) : PickTarget

    data object Add : PickTarget
}

/**
 * Tapping muscles on the body map builds a session (issue #285): the server proposes exercises,
 * the user removes, swaps, or adds, and "Training starten" hands the list to the normal live
 * workout. The figure turns into a checklist at an accessibility font scale.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun SessionBuilderScreen(
    state: SessionBuilderState,
    actions: SessionBuilderActions,
    loadCatalog: suspend () -> List<Exercise>,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.session_builder_title)) },
                navigationIcon = { BackButton(actions.back) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        BuilderList(state, actions, loadCatalog, Modifier.padding(padding))
    }
}

@Composable
private fun BuilderList(
    state: SessionBuilderState,
    actions: SessionBuilderActions,
    loadCatalog: suspend () -> List<Exercise>,
    modifier: Modifier,
) {
    var picking by remember { mutableStateOf<PickTarget?>(null) }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(EDGE),
        verticalArrangement = Arrangement.spacedBy(GAP),
    ) {
        builderHeader(state, actions)
        proposalItems(state, actions, onPick = { picking = it })
        item {
            Button(
                onClick = actions.start,
                enabled = state.canStart,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.training_start)) }
        }
    }
    picking?.let { target ->
        ExerciseDialog(
            target = target,
            loadCatalog = loadCatalog,
            onPick = { exercise ->
                when (target) {
                    is PickTarget.Swap -> actions.swap(target.exerciseId, exercise)
                    PickTarget.Add -> actions.add(exercise)
                }
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

private fun LazyListScope.builderHeader(
    state: SessionBuilderState,
    actions: SessionBuilderActions,
) {
    item { BodyMap(state.selection, actions.toggle, actions.side) }
    item {
        Text(
            stringResource(R.string.session_builder_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    item {
        OutlinedButton(
            onClick = actions.load,
            enabled = state.canLoad,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                stringResource(
                    if (state.proposal.isEmpty()) {
                        R.string.session_builder_suggest
                    } else {
                        R.string.session_builder_resuggest
                    },
                ),
            )
        }
    }
    if (state.loading) item { CircularProgressIndicator() }
    if (state.failed) {
        item {
            Text(
                stringResource(R.string.session_builder_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private fun LazyListScope.proposalItems(
    state: SessionBuilderState,
    actions: SessionBuilderActions,
    onPick: (PickTarget) -> Unit,
) {
    if (!state.loading && state.proposal.isEmpty() && !state.failed) {
        item {
            Text(
                stringResource(R.string.session_builder_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    items(state.proposal, key = { it.exercise.id }) { entry ->
        ProposalRow(
            entry = entry,
            onRemove = { actions.remove(entry.exercise.id) },
            onSwap = { onPick(PickTarget.Swap(entry.exercise.id)) },
        )
    }
    if (state.proposal.isNotEmpty()) {
        item {
            TextButton(onClick = { onPick(PickTarget.Add) }) {
                Text(stringResource(R.string.training_add_exercise))
            }
        }
    }
}

@Composable
private fun ProposalRow(
    entry: SessionProposalEntry,
    onRemove: () -> Unit,
    onSwap: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(entry.exercise.displayName, style = MaterialTheme.typography.bodyLarge)
        Text(
            caption(entry),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onSwap) { Text(stringResource(R.string.training_menu_swap)) }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.catalog_settings_remove)) }
        }
    }
}

@Composable
private fun caption(entry: SessionProposalEntry): String {
    val muscle =
        entry.exercise.muscles
            .firstOrNull { it.role == MuscleRole.Primary }
            ?.muscle
    val shown = if (muscle == null) entry.exercise.muscleGroup else stringResource(muscle.label())
    val labels = mutableListOf<String>()
    for (matched in entry.matchedMuscles) labels += stringResource(matched.label())
    val matched = labels.joinToString(" · ")
    return if (matched.isEmpty()) shown else shown + " · " + matched
}

@Composable
private fun ExerciseDialog(
    target: PickTarget,
    loadCatalog: suspend () -> List<Exercise>,
    onPick: (Exercise) -> Unit,
    onDismiss: () -> Unit,
) {
    val exercises by produceState(emptyList<Exercise>(), target) {
        value = loadCatalog().filter { it.kind != ExerciseKind.Bike }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (target is PickTarget.Swap) {
                        R.string.training_menu_swap
                    } else {
                        R.string.training_add_exercise
                    },
                ),
            )
        },
        text = {
            ExercisePicker(
                exercises,
                onPick,
                Modifier.heightIn(min = 240.dp, max = 360.dp).height(360.dp),
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.training_cancel)) }
        },
    )
}
