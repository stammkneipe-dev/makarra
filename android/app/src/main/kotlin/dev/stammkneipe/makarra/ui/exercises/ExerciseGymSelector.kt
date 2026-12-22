package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.ui.dashColors

/**
 * #363: the shared active gym name with a direct switch to any existing gym or "Keine Präferenz".
 * Reads [LocalGymScope] from the app root; a test or preview without it shows nothing.
 */
@Composable
fun ExerciseGymSelector(modifier: Modifier = Modifier) {
    val scope = LocalGymScope.current ?: return
    val selection = scope.selection
    var expanded by remember { mutableStateOf(false) }
    val activeGym = selection.gyms.firstOrNull { it.id == selection.activeGymId }
    val activeName = activeGym?.name ?: stringResource(R.string.catalog_gym_no_preference)
    Column(modifier.padding(horizontal = 16.dp)) {
        Box {
            GymSelectorChip(stringResource(R.string.catalog_gym_label, activeName), expanded) {
                expanded = true
            }
            GymMenu(selection.gyms, activeGym, expanded, onDismiss = { expanded = false }) {
                expanded = false
            }
        }
        if (selection.switching) {
            Text(
                stringResource(R.string.catalog_gym_switching),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        selection.failure?.let { failure ->
            Text(
                failure.toCatalogFailure().text(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class) // FilterChip is still experimental in Material 3.
@Composable
private fun GymSelectorChip(
    label: String,
    expanded: Boolean,
    onOpen: () -> Unit,
) {
    FilterChip(
        selected = expanded,
        onClick = onOpen,
        label = { Text(label) },
        trailingIcon = {
            Icon(
                painterResource(R.drawable.ic_expand),
                contentDescription = stringResource(R.string.catalog_gym_switch),
            )
        },
        colors =
            FilterChipDefaults.filterChipColors(
                selectedContainerColor = dashColors().kraftFill,
                selectedLabelColor = Color.White,
                selectedTrailingIconColor = Color.White,
            ),
    )
}

@Composable
private fun GymMenu(
    gyms: List<Gym>,
    activeGym: Gym?,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onChosen: () -> Unit,
) {
    val scope = LocalGymScope.current ?: return
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.catalog_gym_no_preference)) },
            leadingIcon = { RadioButton(selected = activeGym == null, onClick = null) },
            onClick = {
                onChosen()
                scope.selection.clearPreference()
            },
        )
        gyms.forEach { gym ->
            DropdownMenuItem(
                text = { Text(gym.name) },
                leadingIcon = { RadioButton(selected = gym.id == activeGym?.id, onClick = null) },
                onClick = {
                    onChosen()
                    scope.selection.activate(gym.id)
                },
            )
        }
    }
}
