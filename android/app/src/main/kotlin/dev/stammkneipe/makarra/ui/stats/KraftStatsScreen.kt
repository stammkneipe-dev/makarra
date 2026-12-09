package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseProgress
import dev.stammkneipe.makarra.model.MuscleSummary
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.label
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.training.kg
import java.util.Locale

private val CHART_HEIGHT = 120.dp
private const val BAR_FILL = 0.6f

/** #164: the week chart, the progression list, and the muscle volume, each as the server sent it. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun KraftStatsScreen(
    state: KraftStatsState,
    onOpen: (ExerciseProgress) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title)) },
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
            section(R.string.stats_weeks_title, state.weeks) { weeks -> item { WeekChart(weeks) } }
            section(R.string.stats_progression_title, state.progression) { list ->
                items(list, key = ExerciseProgress::exerciseId) { ProgressRow(it, onOpen) }
            }
            section(R.string.stats_muscles_title, state.muscles) { list ->
                items(list, key = { it.muscle.name }) { MuscleRow(it) }
            }
        }
    }
}

private fun <T> LazyListScope.section(
    title: Int,
    load: Load<T>,
    content: LazyListScope.(T) -> Unit,
) {
    item { Text(stringResource(title), style = MaterialTheme.typography.titleMedium) }
    when (load) {
        Load.Loading ->
            item {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        is Load.Failed -> item { FailureText(load.failure) }
        is Load.Ready -> content(load.value)
    }
}

/** Bars of strength sessions per week, oldest left, with the target as a line. Empty weeks: no bars. */
@Composable
fun WeekChart(response: WeeksResponse) {
    val current = response.weeks.lastOrNull()
    val bar = MaterialTheme.colorScheme.primary
    val missed = MaterialTheme.colorScheme.outline
    val line = MaterialTheme.colorScheme.error
    val summary =
        stringResource(R.string.stats_week_summary, current?.strengthSessions ?: 0, response.target)
    Text(summary, style = MaterialTheme.typography.headlineSmall)
    current?.let { SecondaryCounts(it) }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(CHART_HEIGHT)
            .semantics { contentDescription = summary },
    ) {
        val weeks = response.weeks
        val top = maxOf(response.target, weeks.maxOfOrNull { it.strengthSessions } ?: 0, 1).toFloat()
        val slot = if (weeks.isEmpty()) size.width else size.width / weeks.size
        weeks.forEachIndexed { i, week ->
            val h = size.height * week.strengthSessions / top
            drawRect(
                color = if (week.metTarget) bar else missed,
                topLeft = Offset(i * slot + slot * (1 - BAR_FILL) / 2, size.height - h),
                size = Size(slot * BAR_FILL, h),
            )
        }
        val y = size.height - size.height * response.target / top
        drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx())
    }
    Text(
        stringResource(R.string.stats_target_line, response.target),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SecondaryCounts(week: WeekStat) {
    Text(
        stringResource(R.string.stats_secondary, week.bikeSessions, week.swimSessions),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ProgressRow(
    progress: ExerciseProgress,
    onOpen: (ExerciseProgress) -> Unit,
) {
    val res = LocalResources.current
    val best = progress.lastBest
    ListItem(
        headlineContent = { Text(progress.exerciseDisplayName) },
        supportingContent = {
            val last =
                best.durationS?.let { stringResource(R.string.stats_last_hold, it) }
                    ?: stringResource(R.string.stats_last_best, kg(best.weightKg), best.reps)
            val e1rm = progress.lastE1rmKg?.let { "\n" + stringResource(R.string.stats_e1rm, kg(it)) }.orEmpty()
            Text(last + "\n" + progress.suggestion.label(res) + e1rm)
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { onOpen(progress) },
    )
}

@Composable
private fun MuscleRow(summary: MuscleSummary) {
    val average = summary.averageSets
    ListItem(
        headlineContent = { Text(stringResource(summary.muscle.label())) },
        supportingContent = {
            Text(
                if (average == null) {
                    stringResource(R.string.stats_muscle_sets, sets(summary.currentSets))
                } else {
                    stringResource(R.string.stats_muscle_sets_average, sets(summary.currentSets), sets(average))
                },
            )
        },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

/** Fractional sets (secondary muscles count half) at one decimal, as sent. */
private fun sets(value: Double): String = String.format(Locale.ROOT, "%.1f", value)
