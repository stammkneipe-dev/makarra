package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashMuted
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import kotlinx.coroutines.launch

@Composable
fun StudioListScreen(
    store: GymStore,
    onNavigate: (String) -> Unit,
    onBack: () -> Unit,
) {
    val gyms by store.gyms.collectAsStateWithLifecycle()
    val loaded by store.loaded.collectAsStateWithLifecycle()
    val failure by store.failure.collectAsStateWithLifecycle()
    val switching by store.switching.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var naming by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(store) { store.load() }
    StudioScaffold(stringResource(R.string.settings_gyms), onBack) { modifier ->
        LazyColumn(
            modifier.fillMaxSize().selectableGroup(),
            contentPadding = PaddingValues(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            failure?.let { problem ->
                item {
                    StudioError(problem)
                    TextButton(onClick = { scope.launch { store.load(force = true) } }) {
                        Text(stringResource(R.string.gym_retry))
                    }
                }
            }
            if (!loaded) {
                if (failure == null) item { DashMuted(stringResource(R.string.skeleton_loading)) }
                return@LazyColumn
            }
            val active = gyms.firstOrNull { it.active }
            item { StudioOverview(active, gyms.isEmpty(), onNavigate) }
            if (gyms.isNotEmpty()) {
                item {
                    val title = if (switching) R.string.catalog_gym_switching else R.string.catalog_gym_switch
                    DashSectionTitle(stringResource(title))
                }
                items(gyms.filterNot { it.active }, key = { it.id }) { gym ->
                    GymChoice(gym, !switching, onSelect = { scope.launch { store.activate(gym.id) } }, onNavigate)
                }
                if (active != null) {
                    item {
                        GymChoice(null, !switching, onSelect = { scope.launch { store.clearPreference() } }, onNavigate)
                    }
                }
            }
            item { AddGymButton(!switching) { naming = true } }
        }
    }
    if (naming) {
        GymNameDialog(null, store::createNamed, onDismiss = { naming = false }) {
            naming = false
            onNavigate(StudioRoute.detail(it.id))
        }
    }
}

@Composable
private fun AddGymButton(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    ProminentButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        enabled = enabled,
    ) {
        Icon(painterResource(R.drawable.ic_add), contentDescription = null)
        Text(stringResource(R.string.gym_add), Modifier.padding(start = Dash.row))
    }
}

@Composable
private fun StudioOverview(
    active: Gym?,
    empty: Boolean,
    onNavigate: (String) -> Unit,
) {
    JournalPanel {
        if (active == null) {
            Icon(painterResource(R.drawable.ic_tab_kraft), null, tint = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(if (empty) R.string.gym_none else R.string.catalog_gym_no_preference),
                style = MaterialTheme.typography.headlineMedium,
            )
            DashMuted(stringResource(if (empty) R.string.gym_intro else R.string.gym_no_preference_hint))
        } else {
            Column {
                ActiveGymLabel()
                StudioLink(active.name, style = MaterialTheme.typography.headlineMedium) {
                    onNavigate(StudioRoute.detail(active.id))
                }
            }
            HorizontalDivider(color = dashColors().hairline)
            Column {
                StudioLink(stringResource(R.string.gym_equipment_title), active.equipmentCaption(PREVIEW_ITEMS)) {
                    onNavigate(StudioRoute.equipment(active.id))
                }
                StudioLink(stringResource(R.string.gym_weights), active.weightCaption()) {
                    onNavigate(StudioRoute.weights(active.id))
                }
            }
        }
    }
}

private const val PREVIEW_ITEMS = 3

@Composable
private fun GymChoice(
    gym: Gym?,
    enabled: Boolean,
    onSelect: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    DashCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = Dash.touchTarget)
                    .selectable(false, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dash.gap),
            ) {
                RadioButton(selected = false, onClick = null, enabled = enabled)
                Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                    val name = gym?.name ?: stringResource(R.string.catalog_gym_no_preference)
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    DashMuted(gym?.equipmentCaption(PREVIEW_ITEMS) ?: stringResource(R.string.gym_no_preference_hint))
                }
            }
            if (gym != null) {
                IconButton(onClick = { onNavigate(StudioRoute.detail(gym.id)) }) {
                    val edit = stringResource(R.string.gym_edit_named, gym.name)
                    Icon(painterResource(R.drawable.ic_gym_edit), edit, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
