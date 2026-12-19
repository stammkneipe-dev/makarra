package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.ReadyWorkout
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.home.HomeCatalog
import dev.stammkneipe.makarra.ui.home.label
import dev.stammkneipe.makarra.ui.home.workoutBadge

/**
 * "Fertige Trainings" in "Training planen" (ADR-037), next to "Letztes Training wiederholen" and the
 * "Vorschläge": grouped by focus, each with its minutes. Only what "Meine Ausstattung" can do shows.
 * Nothing shows when the server lists none (an older Worker).
 */
internal fun LazyListScope.readySources(
    ready: ReadySource,
    equipment: HomeEquipment,
    onChoose: (ReadyWorkout) -> Unit,
) {
    if (ready.workouts.isEmpty()) return
    val sections = HomeCatalog.readySections(ready.workouts, equipment)
    item(key = "ready-title") { DashSectionTitle(stringResource(R.string.home_ready_title)) }
    ready.failure?.let { failure -> item(key = "ready-failure") { FailureText(failure) } }
    if (sections.isEmpty()) {
        item(key = "ready-none") { Hint(R.string.home_ready_none) }
        return
    }
    sections.forEach { section ->
        item(key = "ready-${section.category.name}") {
            Text(
                stringResource(section.category.label()),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(section.items, key = { "ready-${it.id}" }) { workout ->
            SourceRow(workout.displayTitle, workoutBadge(workout.estimatedMinutes, workout.requires)) {
                onChoose(workout)
            }
        }
    }
    item(key = "ready-footer") { Hint(R.string.home_ready_footer) }
}

@Composable
private fun Hint(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
