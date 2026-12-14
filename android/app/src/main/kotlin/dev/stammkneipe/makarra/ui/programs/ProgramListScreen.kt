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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load

/**
 * #161: the active run with "Heutiges Training" (disabled without a next session), then every program.
 * No run is the list alone.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun ProgramListScreen(
    state: ProgramListState,
    onOpen: (Program) -> Unit,
    onToday: () -> Unit,
    onDismissFailure: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.programs_title)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.failure?.let { failure ->
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { FailureText(failure) }
                        TextButton(onClick = onDismissFailure, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.planning_ok))
                        }
                    }
                }
            }
            state.run?.let { run -> item { RunCard(run, state.fetchingPlan, onToday) } }
            when (val programs = state.programs) {
                Load.Loading ->
                    item {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                is Load.Failed -> item { FailureText(programs.failure) }
                is Load.Ready -> items(programs.value, key = Program::id) { program -> ProgramRow(program, onOpen) }
            }
        }
    }
}

@Composable
private fun RunCard(
    run: ProgramRun,
    fetching: Boolean,
    onToday: () -> Unit,
) {
    val next = run.next
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.programs_running), style = MaterialTheme.typography.labelLarge)
            Text(run.title, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.programs_progress, run.sessionsDone, run.sessionsTotal),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                if (next == null) {
                    stringResource(R.string.programs_no_next)
                } else {
                    stringResource(R.string.programs_next, next.workoutTitle, next.week)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            ProminentButton(
                onClick = onToday,
                enabled = next != null && !fetching,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.programs_today)) }
        }
    }
}

@Composable
private fun ProgramRow(
    program: Program,
    onOpen: (Program) -> Unit,
) {
    ListItem(
        headlineContent = { Text(program.displayTitle) },
        supportingContent = {
            val frequency = stringResource(R.string.programs_frequency, program.sessionsPerWeek, program.weeks)
            Text(if (program.builtin) frequency else frequency + " · " + stringResource(R.string.programs_own))
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { onOpen(program) },
    )
}
