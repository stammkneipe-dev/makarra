package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import kotlinx.coroutines.launch

@Composable
internal fun StudioDetailScreen(
    gym: Gym,
    store: GymStore,
    onNavigate: (String) -> Unit,
    onBack: () -> Unit,
) {
    var renaming by rememberSaveable(gym.id) { mutableStateOf(false) }
    var deleting by rememberSaveable(gym.id) { mutableStateOf(false) }
    StudioScaffold(stringResource(R.string.gym_edit_title), onBack) { modifier ->
        LazyColumn(
            modifier.fillMaxSize(),
            contentPadding = PaddingValues(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.pad),
        ) {
            item { GymIdentity(gym, store) { renaming = true } }
            item {
                DashCard {
                    StudioLink(stringResource(R.string.gym_equipment_title), gym.equipmentCaption()) {
                        onNavigate(StudioRoute.equipment(gym.id))
                    }
                    HorizontalDivider(color = dashColors().hairline)
                    StudioLink(stringResource(R.string.gym_weights), gym.weightCaption()) {
                        onNavigate(StudioRoute.weights(gym.id))
                    }
                    HorizontalDivider(color = dashColors().hairline)
                    StudioLink(
                        stringResource(R.string.gym_rules),
                        stringResource(R.string.gym_rules_count, gym.exerciseAllow.size, gym.exerciseDeny.size),
                    ) { onNavigate(StudioRoute.rules(gym.id)) }
                }
            }
            item {
                TextButton(onClick = { deleting = true }, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                    Icon(painterResource(R.drawable.ic_delete), null, tint = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.gym_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (renaming) {
        GymNameDialog(gym.name, { store.rename(gym.id, it) }, { renaming = false }) { renaming = false }
    }
    if (deleting) {
        DeleteGymDialog(gym.name, { store.delete(gym.id) }, { deleting = false }, onBack)
    }
}

@Composable
private fun GymIdentity(
    gym: Gym,
    store: GymStore,
    onRename: () -> Unit,
) {
    val switching by store.switching.collectAsStateWithLifecycle()
    val failure by store.failure.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    JournalPanel {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
            if (gym.active) ActiveGymLabel()
            Text(gym.name, style = MaterialTheme.typography.headlineMedium)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            if (!gym.active) {
                ProminentButton(
                    onClick = { scope.launch { store.activate(gym.id) } },
                    modifier = Modifier.heightIn(min = Dash.touchTarget),
                    enabled = !switching,
                ) {
                    Text(stringResource(if (switching) R.string.catalog_gym_switching else R.string.gym_activate))
                }
            }
            TextButton(onClick = onRename, enabled = !switching) { Text(stringResource(R.string.gym_rename)) }
        }
        failure?.let { StudioError(it) }
    }
}
