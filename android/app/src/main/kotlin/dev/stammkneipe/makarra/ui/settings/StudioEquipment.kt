package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.EquipmentGroup
import dev.stammkneipe.makarra.model.EquipmentId
import dev.stammkneipe.makarra.model.group
import dev.stammkneipe.makarra.ui.dashColors

/** Grouped equipment. Saving sends `equipment_detail`; an empty set means no filter. */
@Composable
fun StudioEquipmentScreen(
    selected: Set<EquipmentId>,
    onToggle: (EquipmentId) -> Unit,
    onGroup: (EquipmentGroup, Boolean) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    StudioScaffold(stringResource(R.string.gym_equipment_title), onBack, onSave) { modifier ->
        LazyColumn(modifier.fillMaxSize()) {
            EquipmentGroup.entries.forEach { group ->
                item(key = group.name) { GroupHeader(group, onGroup) }
                items(EquipmentId.entries.filter { it.group() == group }, key = { it.name }) { id ->
                    EquipmentRow(id, id in selected, onToggle)
                }
            }
        }
    }
}

@Composable
private fun GroupHeader(
    group: EquipmentGroup,
    onGroup: (EquipmentGroup, Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(group.label()), style = MaterialTheme.typography.titleSmall)
        Row {
            TextButton(onClick = { onGroup(group, true) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.gym_all))
            }
            TextButton(onClick = { onGroup(group, false) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.gym_none_in_group))
            }
        }
    }
    HorizontalDivider(color = dashColors().hairline)
}

@Composable
private fun EquipmentRow(
    id: EquipmentId,
    checked: Boolean,
    onToggle: (EquipmentId) -> Unit,
) {
    ListItem(
        headlineContent = { Text(stringResource(id.label())) },
        trailingContent = {
            Checkbox(checked = checked, onCheckedChange = { onToggle(id) }, colors = kraftCheckColors())
        },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}
