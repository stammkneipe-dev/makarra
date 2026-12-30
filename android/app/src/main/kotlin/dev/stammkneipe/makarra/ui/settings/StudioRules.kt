package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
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
import dev.stammkneipe.makarra.model.ExerciseRules
import dev.stammkneipe.makarra.ui.planning.Call

/** Allow and hide lists. Adding to one removes the exercise from the other first. */
@Composable
fun StudioRulesScreen(
    rules: ExerciseRules,
    exercises: List<Exercise>,
    onSave: suspend (ExerciseRules) -> Call<*>,
    onBack: () -> Unit,
) {
    var draft by remember(rules) { mutableStateOf(rules) }
    var picking by remember { mutableStateOf<Boolean?>(null) }
    StudioScaffold(stringResource(R.string.gym_rules), onBack, { onSave(draft) }, draft != rules) { modifier ->
        LazyColumn(modifier.fillMaxSize()) {
            item { RuleHeader(R.string.gym_allowed) { picking = true } }
            items(draft.allow, key = { "a$it" }) { id ->
                RuleRow(nameOf(exercises, id)) { draft = draft.remove(id) }
            }
            item { RuleHeader(R.string.gym_hidden) { picking = false } }
            items(draft.deny, key = { "d$it" }) { id ->
                RuleRow(nameOf(exercises, id)) { draft = draft.remove(id) }
            }
        }
    }
    val allow = picking
    if (allow != null) {
        ExercisePickDialog(
            exercises,
            onPick = { id ->
                draft = if (allow) draft.allow(id) else draft.deny(id)
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun RuleHeader(
    title: Int,
    onAdd: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 12.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = onAdd, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.gym_add_exercise))
        }
    }
}

@Composable
private fun RuleRow(
    name: String,
    onRemove: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(name) },
        trailingContent = {
            TextButton(onClick = onRemove, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.gym_remove))
            }
        },
    )
}

internal fun nameOf(
    exercises: List<Exercise>,
    id: String,
): String = exercises.firstOrNull { it.id == id }?.displayName ?: id
