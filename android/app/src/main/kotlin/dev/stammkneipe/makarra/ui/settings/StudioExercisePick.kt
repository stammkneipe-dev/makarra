package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.ui.exercises.filterExercises

/** Unfiltered exercise search. The rules picker must see exercises the gym would otherwise hide. */
@Composable
internal fun ExercisePickDialog(
    exercises: List<Exercise>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = filterExercises(exercises, query)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gym_add_exercise)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(R.string.catalog_search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (shown.isEmpty()) {
                    item {
                        val message = if (exercises.isEmpty()) R.string.gym_catalog_empty else R.string.gym_no_matches
                        Text(stringResource(message), Modifier.padding(12.dp))
                    }
                }
                items(shown, key = { it.id }) { exercise ->
                    ListItem(
                        headlineContent = { Text(exercise.displayName) },
                        modifier = Modifier.clickable { onPick(exercise.id) }.heightIn(min = 48.dp),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.training_cancel)) }
        },
    )
}
