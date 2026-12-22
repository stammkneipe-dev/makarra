package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.text
import dev.stammkneipe.makarra.ui.exercises.toCatalogFailure
import kotlinx.coroutines.launch

/** Einstellungen → Studio: the gym list. One gym opens its equipment, weights and rules. */
@Composable
fun StudioListScreen(
    store: GymStore,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
) {
    val gyms by store.gyms.collectAsStateWithLifecycle()
    val noPreference by store.noPreference.collectAsStateWithLifecycle()
    val failure by store.failure.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { store.load() }
    var naming by remember { mutableStateOf(false) }
    val activeId = if (noPreference) null else gyms.firstOrNull { it.active }?.id
    StudioScaffold(stringResource(R.string.settings_gyms), onBack) { modifier ->
        LazyColumn(modifier.fillMaxSize()) {
            item(key = "no-preference") {
                ListItem(
                    leadingContent = {
                        RadioButton(
                            selected = activeId == null,
                            onClick = { scope.launch { store.clearPreference() } },
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.catalog_gym_no_preference)) },
                    modifier =
                        Modifier.heightIn(min = 48.dp).clickable {
                            scope.launch { store.clearPreference() }
                        },
                )
                HorizontalDivider(color = dashColors().hairline)
            }
            items(gyms, key = { it.id }) { gym ->
                GymLine(gym, selected = gym.id == activeId, onOpen) {
                    scope.launch { store.activate(gym.id) }
                }
                HorizontalDivider(color = dashColors().hairline)
            }
            failure?.let { problem ->
                item(key = "failure") {
                    Text(
                        problem.toCatalogFailure().text(),
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            item {
                WideButton(R.string.gym_add, { naming = true }, Modifier.padding(12.dp))
            }
        }
    }
    if (naming) {
        NameDialog { name ->
            naming = false
            if (name != null) scope.launch { store.createNamed(name)?.let(onOpen) }
        }
    }
}

@Composable
private fun GymLine(
    gym: Gym,
    selected: Boolean,
    onOpen: (String) -> Unit,
    onActivate: () -> Unit,
) {
    ListItem(
        leadingContent = { RadioButton(selected = selected, onClick = onActivate) },
        headlineContent = { Text(gym.name) },
        supportingContent = { Text(stringResource(R.string.gym_equipment_title)) },
        modifier = Modifier.heightIn(min = 48.dp).clickable { onOpen(gym.id) },
    )
}

@Composable
private fun NameDialog(onResult: (String?) -> Unit) {
    var name by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { onResult(null) },
        title = { Text(stringResource(R.string.gym_new)) },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.gym_name)) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                enabled = name.isNotBlank(),
                onClick = { onResult(name) },
            ) { Text(stringResource(R.string.settings_save)) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { onResult(null) }) {
                Text(stringResource(R.string.training_cancel))
            }
        },
    )
}
