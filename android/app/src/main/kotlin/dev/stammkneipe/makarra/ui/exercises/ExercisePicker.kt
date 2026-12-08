package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise

/**
 * The reusable exercise picker: a search field over [Exercise.displayName] and the matching rows. Archived own
 * exercises are left out; nothing else is. A caller that must not offer bike filters [exercises] itself.
 */
@Composable
fun ExercisePicker(
    exercises: List<Exercise>,
    onPick: (Exercise) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val offered = remember(exercises) { pickable(exercises) }
    Column(modifier) {
        ExerciseSearchField(query, onQuery = { query = it })
        ExerciseRows(filterExercises(offered, query), onPick, Modifier.weight(1f))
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
            ExerciseRow(exercise, onClick = { onPick(exercise) })
            HorizontalDivider()
        }
    }
}

@Composable
private fun ExerciseRow(
    exercise: Exercise,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(exercise.displayName) },
        supportingContent =
            if (exercise.isOwn) {
                { Text(stringResource(R.string.catalog_own_badge)) }
            } else {
                null
            },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onClick),
    )
}
