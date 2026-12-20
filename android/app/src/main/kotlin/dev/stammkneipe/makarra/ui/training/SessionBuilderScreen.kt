package dev.stammkneipe.makarra.ui.training

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.MuscleRole
import dev.stammkneipe.makarra.model.SessionProposalEntry
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.ExerciseInfoDialog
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
 * workout.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun SessionBuilderScreen(
    state: SessionBuilderState,
    actions: SessionBuilderActions,
    loadCatalog: suspend () -> List<Exercise>,
) {
    val review = state.step == BuilderStep.Review
    val title = if (review) R.string.session_builder_review else R.string.session_builder_title
    BackHandler(enabled = review, onBack = actions.editSelection)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = { BackButton(if (review) actions.editSelection else actions.back) },
            )
        },
        bottomBar = { BuilderBar(state, actions) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        key(review) { BuilderList(state, actions, loadCatalog, Modifier.padding(padding)) }
    }
}

@Composable
private fun BuilderBar(
    state: SessionBuilderState,
    actions: SessionBuilderActions,
) {
    val review = state.step == BuilderStep.Review
    Column(
        Modifier.navigationBarsPadding().padding(horizontal = EDGE, vertical = Dash.row),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        if (state.failed) {
            Text(stringResource(R.string.session_builder_failed), color = MaterialTheme.colorScheme.error)
        }
        ProminentButton(
            onClick = if (review) actions.start else actions.load,
            enabled = if (review) state.canStart else state.canLoad,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        ) {
            if (state.loading) CircularProgressIndicator(Modifier.padding(end = Dash.row).size(20.dp))
            Text(stringResource(if (review) R.string.training_start else R.string.session_builder_suggest))
        }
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
    var info by remember { mutableStateOf<Exercise?>(null) }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(EDGE),
        verticalArrangement = Arrangement.spacedBy(GAP),
    ) {
        if (state.step == BuilderStep.Review) {
            proposalItems(state, actions, onPick = { picking = it }, onInfo = { info = it })
        } else {
            item { BodyMap(state.selection, actions.toggle, Modifier.fillMaxWidth()) }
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
    info?.let { exercise -> ExerciseInfoDialog(exercise = exercise, loading = false, onDismiss = { info = null }) }
}

private fun LazyListScope.proposalItems(
    state: SessionBuilderState,
    actions: SessionBuilderActions,
    onPick: (PickTarget) -> Unit,
    onInfo: (Exercise) -> Unit,
) {
    item {
        val names = state.selection.ordered.map { stringResource(it.label()) }
        Text(names.joinToString(" · "), style = MaterialTheme.typography.titleMedium)
    }
    if (state.proposal.isEmpty()) {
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
            onInfo = { onInfo(entry.exercise) },
        )
    }
    item {
        OutlinedButton(onClick = { onPick(PickTarget.Add) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.training_add_exercise))
        }
    }
}

@Composable
private fun ProposalRow(
    entry: SessionProposalEntry,
    onRemove: () -> Unit,
    onSwap: () -> Unit,
    onInfo: () -> Unit,
) {
    Card(Modifier.fillMaxWidth(), shape = Dash.cardRadius) {
        Column(Modifier.padding(start = 16.dp, end = Dash.row, top = Dash.row, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(entry.exercise.displayName, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        caption(entry),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onInfo, modifier = Modifier.size(Dash.largeTarget)) {
                    Icon(
                        painterResource(R.drawable.ic_info),
                        contentDescription = stringResource(R.string.training_info_label, entry.exercise.displayName),
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onSwap) { Text(stringResource(R.string.training_menu_swap)) }
                TextButton(onClick = onRemove) { Text(stringResource(R.string.catalog_settings_remove)) }
            }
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
    return matched.ifEmpty { shown }
}

@Composable
private fun ExerciseDialog(
    target: PickTarget,
    loadCatalog: suspend () -> List<Exercise>,
    onPick: (Exercise) -> Unit,
    onDismiss: () -> Unit,
) {
    val onlyMine =
        dev.stammkneipe.makarra.ui.exercises.LocalGymScope.current
            ?.onlyMine
    val exercises by produceState(emptyList<Exercise>(), target, onlyMine) {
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
