package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.isAvailableAt
import dev.stammkneipe.makarra.model.rankedAt
import dev.stammkneipe.makarra.ui.Dash

/** The active gym's equipment (#291); null means no preference. Provided once at the app root. */
val LocalGymEquipment = staticCompositionLocalOf<List<ExerciseEquipment>?> { null }

/**
 * The reusable exercise picker: a search field over [Exercise.displayName] and the matching rows. Archived own
 * exercises are left out; nothing else is. A caller that must not offer bike filters [exercises] itself.
 * Exercises the active gym has no equipment for stay listed, marked, and after the available ones.
 */
@Composable
fun ExercisePicker(
    exercises: List<Exercise>,
    onPick: (Exercise) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var info by remember { mutableStateOf<Exercise?>(null) }
    val equipment = LocalGymEquipment.current
    val offered = remember(exercises, equipment) { pickable(exercises).rankedAt(equipment) }
    Column(modifier) {
        ExerciseSearchField(query, onQuery = { query = it })
        ExerciseRows(filterExercises(offered, query), onPick, Modifier.weight(1f), equipment, onInfo = { info = it })
    }
    info?.let { exercise -> ExerciseInfoDialog(exercise = exercise, loading = false, onDismiss = { info = null }) }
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
    onInfo: ((Exercise) -> Unit)? = null,
) {
    if (exercises.isEmpty()) {
        Text(
            stringResource(R.string.catalog_empty),
            Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    LazyColumn(modifier) {
        items(exercises, key = Exercise::id) { exercise ->
            ExerciseRow(exercise, equipment, onInfo = onInfo, onClick = { onPick(exercise) })
            HorizontalDivider()
        }
    }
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
