package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.EquipmentGroup
import dev.stammkneipe.makarra.model.EquipmentId
import dev.stammkneipe.makarra.model.canonicalEquipment
import dev.stammkneipe.makarra.model.group
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashMuted
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.Call

@Composable
fun StudioEquipmentScreen(
    initial: List<EquipmentId>,
    onSave: suspend (List<EquipmentId>) -> Call<*>,
    onBack: () -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(initial.toSet()) }
    var query by rememberSaveable { mutableStateOf("") }
    val resources = LocalResources.current
    val groups =
        EquipmentId.entries
            .filter {
                resources.getString(it.label()).contains(query.trim(), ignoreCase = true)
            }.groupBy { it.group() }
    StudioScaffold(
        stringResource(R.string.gym_equipment_title),
        onBack,
        onSave = { onSave(canonicalEquipment(selected)) },
        saveEnabled = selected != initial.toSet(),
    ) { modifier ->
        LazyColumn(modifier.fillMaxSize()) {
            item {
                EquipmentSearch(query, selected.size) { query = it }
                if (groups.isEmpty()) {
                    Text(stringResource(R.string.gym_no_matches), Modifier.padding(horizontal = Dash.edge))
                }
            }
            groups.forEach { (group, ids) ->
                stickyHeader(key = group.name) {
                    GroupHeader(group, query.isBlank()) { on ->
                        selected = if (on) selected + ids else selected - ids.toSet()
                    }
                }
                items(ids, key = { it.name }) { id ->
                    EquipmentRow(id, id in selected) {
                        selected = if (it) selected + id else selected - id
                    }
                }
            }
        }
    }
}

@Composable
private fun EquipmentSearch(
    query: String,
    count: Int,
    onQuery: (String) -> Unit,
) {
    Column(Modifier.padding(Dash.edge), verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.gym_search)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.catalog_filter_clear))
                    }
                }
            },
        )
        DashMuted(
            if (count == 0) {
                stringResource(R.string.gym_unfiltered)
            } else {
                stringResource(R.string.gym_selected, count, EquipmentId.entries.size)
            },
        )
    }
}

@Composable
private fun GroupHeader(
    group: EquipmentGroup,
    showActions: Boolean,
    onGroup: (Boolean) -> Unit,
) {
    Column(Modifier.background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget).padding(horizontal = Dash.edge),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(group.label()), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (showActions) {
                TextButton(onClick = { onGroup(true) }) { Text(stringResource(R.string.gym_all)) }
                TextButton(onClick = { onGroup(false) }) { Text(stringResource(R.string.gym_none_in_group)) }
            }
        }
        HorizontalDivider(color = dashColors().hairline)
    }
}

@Composable
private fun EquipmentRow(
    id: EquipmentId,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .toggleable(checked, role = Role.Checkbox, onValueChange = onToggle)
            .heightIn(min = Dash.largeTarget)
            .padding(horizontal = Dash.edge, vertical = Dash.row),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        Text(stringResource(id.label()), Modifier.weight(1f))
        Checkbox(checked, onCheckedChange = null, colors = kraftCheckColors())
    }
}
