package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind

private val ROW_MIN_HEIGHT = 48.dp

/**
 * Stand-in until the catalog's `ExercisePicker` (issue #154) is merged: the mirrored exercises in one list,
 * bike exercises left out because they are sessions of their own. The lead replaces this with
 * `ExercisePicker(onPick = …)` and deletes the file.
 */
@Composable
fun TemporaryExercisePicker(
    load: suspend () -> List<Exercise>,
    onPick: (Exercise) -> Unit,
    onDismiss: () -> Unit,
) {
    var exercises by remember { mutableStateOf<List<Exercise>?>(null) }
    LaunchedEffect(load) { exercises = load().filter { it.kind != ExerciseKind.Bike && it.archivedAt == null } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.training_add_exercise)) },
        text = {
            val list = exercises
            when {
                list == null -> Text(stringResource(R.string.training_picker_loading))
                list.isEmpty() -> Text(stringResource(R.string.training_picker_empty))
                else ->
                    LazyColumn {
                        items(list, key = { it.id }) { exercise ->
                            ListItem(
                                headlineContent = { Text(exercise.displayName) },
                                modifier = Modifier.heightIn(min = ROW_MIN_HEIGHT).clickable { onPick(exercise) },
                            )
                        }
                    }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.training_cancel)) } },
    )
}
