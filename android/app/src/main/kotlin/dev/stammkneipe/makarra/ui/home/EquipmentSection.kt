package dev.stammkneipe.makarra.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.HomeItem
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.dashColors

/**
 * "Meine Ausstattung" in Einstellungen (ADR-037): a multi-select of Studio, Band, Kettlebell and
 * Kurzhanteln. Nothing selected is bodyweight only. Chips are checkboxes for TalkBack.
 */
@Composable
fun EquipmentSection(
    value: HomeEquipment,
    onChange: (HomeEquipment) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        DashSectionTitle(stringResource(R.string.home_equipment_title))
        DashCard {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Dash.row),
                verticalArrangement = Arrangement.spacedBy(Dash.row),
            ) {
                Chip(stringResource(R.string.home_equipment_gym), value.gym) { onChange(value.copy(gym = it)) }
                HomeItem.entries.forEach { item ->
                    Chip(stringResource(item.label()), item in value.items) { on ->
                        onChange(value.copy(items = if (on) value.items + item else value.items - item))
                    }
                }
            }
            if (value.bodyweightOnly) {
                Text(
                    stringResource(R.string.home_equipment_bodyweight_only),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                stringResource(R.string.home_equipment_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Selected is Makarra orange with a white label (5.1:1), never the Material default green. */
@Composable
private fun Chip(
    label: String,
    selected: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = { onToggle(!selected) },
        label = { Text(label, style = MaterialTheme.typography.bodyLarge) },
        colors =
            FilterChipDefaults.filterChipColors(
                selectedContainerColor = dashColors().kraftFill,
                selectedLabelColor = Color.White,
                selectedLeadingIconColor = Color.White,
            ),
        modifier =
            Modifier.heightIn(min = Dash.touchTarget).semantics {
                role = Role.Checkbox
                toggleableState = ToggleableState(selected)
            },
    )
}
