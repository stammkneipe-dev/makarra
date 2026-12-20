package dev.stammkneipe.makarra.ui.programs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.home.LocalHomeEquipment
import dev.stammkneipe.makarra.ui.home.workoutBadge
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load

/**
 * iOS `ProgramListView` ("Trainingspläne"): Makarra's programs, then own ones. An own program is deleted by a
 * swipe (with a TalkBack action) and a confirm; "Aus Vorlagen zusammenstellen" sits under the own programs
 * when there are templates to compose from. The running program lives on the Kraft tab, as on iOS.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun ProgramListScreen(
    state: ProgramListState,
    hasTemplates: Boolean,
    actions: ProgramListActions,
) {
    var doomed by rememberSaveable { mutableStateOf<String?>(null) }
    val equipment = LocalHomeEquipment.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.programs_title)) },
                navigationIcon = { BackButton(actions::back) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.row),
        ) {
            state.failure?.let { failure ->
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { FailureText(failure) }
                        TextButton(
                            onClick = actions::dismissFailure,
                            modifier = Modifier.heightIn(min = Dash.touchTarget),
                        ) { Text(stringResource(R.string.planning_ok)) }
                    }
                }
            }
            when (val programs = state.programs) {
                Load.Loading ->
                    item {
                        Box(Modifier.fillMaxWidth().padding(Dash.pad), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                is Load.Failed -> item { FailureText(programs.failure) }
                is Load.Ready -> sections(state, equipment, hasTemplates, actions) { doomed = it.id }
            }
        }
    }
    state.own.firstOrNull { it.id == doomed }?.let { program ->
        AlertDialog(
            onDismissRequest = { doomed = null },
            title = { Text(stringResource(R.string.programs_delete_title)) },
            text = { Text(stringResource(R.string.programs_delete_text, program.displayTitle)) },
            confirmButton = {
                TextButton(onClick = {
                    actions.delete(program)
                    doomed = null
                }) { Text(stringResource(R.string.planning_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { doomed = null }) { Text(stringResource(R.string.programs_cancel)) }
            },
        )
    }
}

private fun LazyListScope.sections(
    state: ProgramListState,
    equipment: HomeEquipment,
    hasTemplates: Boolean,
    actions: ProgramListActions,
    onDelete: (Program) -> Unit,
) {
    builtinSections(state.builtin, equipment, actions::open)
    item { Box(Modifier.padding(top = Dash.gap)) { DashSectionTitle(stringResource(R.string.programs_mine)) } }
    items(state.own, key = { "own-${it.id}" }) { program -> OwnProgramRow(program, actions::open, onDelete) }
    if (state.own.isEmpty()) {
        item {
            Text(
                stringResource(R.string.programs_none_own),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    // Without own templates there is nothing to compose from.
    if (hasTemplates) {
        item {
            OutlinedButton(
                onClick = actions::compose,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(R.string.programs_compose)) }
        }
    }
}

/** An own program: swipe from the end to delete, as iOS; TalkBack gets the same action. */
@OptIn(ExperimentalMaterial3Api::class) // SwipeToDismissBox is still experimental in Material 3.
@Composable
private fun OwnProgramRow(
    program: Program,
    onOpen: (Program) -> Unit,
    onDelete: (Program) -> Unit,
) {
    val swipe = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue == SwipeToDismissBoxValue.EndToStart) {
            onDelete(program)
            swipe.snapTo(SwipeToDismissBoxValue.Settled)
        }
    }
    val label = stringResource(R.string.planning_delete)
    SwipeToDismissBox(
        state = swipe,
        backgroundContent = {
            Box(Modifier.fillMaxSize().padding(horizontal = Dash.pad), contentAlignment = Alignment.CenterEnd) {
                Text(label, color = MaterialTheme.colorScheme.error)
            }
        },
        enableDismissFromStartToEnd = false,
        modifier =
            Modifier.semantics {
                customActions = listOf(CustomAccessibilityAction(label) { onDelete(program).let { true } })
            },
    ) { ProgramRow(program, onOpen) }
}

@Composable
internal fun ProgramRow(
    program: Program,
    onOpen: (Program) -> Unit,
) {
    val minutes = program.workouts.mapNotNull { it.estimatedMinutes }.maxOrNull()
    ListItem(
        headlineContent = { Text(program.displayTitle) },
        supportingContent = {
            Column {
                Text(stringResource(R.string.programs_frequency, program.sessionsPerWeek, program.weeks))
                // An older server sends no `requires`; then there is nothing honest to show.
                program.requires?.let { Text(workoutBadge(minutes, it)) }
            }
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = Dash.touchTarget)
                .clickable(role = Role.Button) { onOpen(program) },
    )
}
