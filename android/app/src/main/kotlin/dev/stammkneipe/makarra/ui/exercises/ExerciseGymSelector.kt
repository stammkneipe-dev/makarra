package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.ui.Dash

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
    Column(modifier) {
        Box {
            GymSelectorLabel(stringResource(R.string.catalog_gym_label, activeName)) {
                expanded = true
            }
            GymMenu(selection.gyms, activeGym, expanded, onDismiss = { expanded = false }) {
                expanded = false
            }
        }
        if (selection.switching) {
            CatalogMessage(stringResource(R.string.catalog_gym_switching), error = false)
        }
        selection.failure?.let { failure ->
            CatalogMessage(failure.toCatalogFailure().text(), error = true)
        }
    }
}

@Composable
private fun GymSelectorLabel(
    label: String,
    onOpen: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dash.touchTarget)
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.catalog_gym_switch),
                onClick = onOpen,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        Image(painterResource(R.drawable.share_plate_mark), contentDescription = null, modifier = Modifier.size(40.dp))
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )
        Icon(painterResource(R.drawable.ic_expand), contentDescription = null)
    }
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
