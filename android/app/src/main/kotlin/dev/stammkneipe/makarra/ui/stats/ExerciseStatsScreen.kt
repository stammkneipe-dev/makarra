package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.HistoryEntry
import dev.stammkneipe.makarra.model.PersonalBest
import dev.stammkneipe.makarra.model.SetSnapshot
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.training.clock
import dev.stammkneipe.makarra.ui.training.kg

/**
 * One exercise, pushed from the progression list: the "Verlauf" chart on top as iOS `ExerciseProgressDetail`,
 * then personal bests and each session with its working sets and the server's e1RM.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun ExerciseStatsScreen(
    state: ExerciseStatsState,
    onBack: () -> Unit,
) {
    val title =
        when (state) {
            is ExerciseStatsState.Ready -> state.history.exercise.displayName
            else -> stringResource(R.string.stats_title)
        }
    Scaffold(
        topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { BackButton(onBack) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        when (state) {
            ExerciseStatsState.Loading, ExerciseStatsState.Gone ->
                Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            is ExerciseStatsState.Failed -> Box(Modifier.padding(padding).padding(16.dp)) { FailureText(state.failure) }
            is ExerciseStatsState.Ready ->
                LazyColumn(
                    Modifier.padding(padding).fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val points = progressPoints(state.history)
                    if (points.isNotEmpty()) item(key = "chart") { DashCard { ProgressChartCard(points) } }
                    item { Bests(state.best) }
                    item {
                        Text(stringResource(R.string.stats_history_title), style = MaterialTheme.typography.titleMedium)
                    }
                    items(state.history.entries, key = HistoryEntry::sessionId) { HistoryRow(it) }
                }
        }
    }
}

@Composable
private fun Bests(best: PersonalBest) {
    Text(stringResource(R.string.stats_best_title), style = MaterialTheme.typography.titleMedium)
    best.bestWeight?.let { BestRow(R.string.stats_best_weight, snapshot(it)) }
    best.bestReps?.let { BestRow(R.string.stats_best_reps, snapshot(it)) }
    best.bestEpley1Rm?.let {
        BestRow(R.string.stats_best_e1rm, stringResource(R.string.stats_kg, kg(it, currentLocale())))
    }
    best.bestDuration?.let { BestRow(R.string.stats_best_duration, it.durationS?.let(::clock) ?: snapshot(it)) }
    if (listOf(best.bestWeight, best.bestReps, best.bestEpley1Rm, best.bestDuration).all { it == null }) {
        Text(stringResource(R.string.stats_best_none), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun snapshot(set: SetSnapshot): String =
    stringResource(R.string.stats_set, kg(set.weightKg, currentLocale()), set.reps) + " · " + set.performedOn.iso

@Composable
private fun BestRow(
    label: Int,
    value: String,
) {
    ListItem(
        headlineContent = { Text(value) },
        overlineContent = { Text(stringResource(label)) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    )
}

@Composable
private fun HistoryRow(entry: HistoryEntry) {
    val res = LocalResources.current
    ListItem(
        headlineContent = { Text(entry.performedOn.iso) },
        supportingContent = {
            val sets = entry.sets.joinToString(", ") { it.label(res) }
            val e1rm =
                entry.e1rm
                    ?.let {
                        "\n" + stringResource(R.string.stats_e1rm, kg(it.e1rmKg, currentLocale()))
                    }.orEmpty()
            Text(sets + e1rm)
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    )
}
