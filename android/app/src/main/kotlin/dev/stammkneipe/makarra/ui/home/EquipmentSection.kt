package dev.stammkneipe.makarra.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.HomeItem
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalChoice
import dev.stammkneipe.makarra.ui.JournalTitle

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
        JournalTitle(stringResource(R.string.home_equipment_title))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
            verticalArrangement = Arrangement.spacedBy(Dash.row),
        ) {
            JournalChoice(stringResource(R.string.home_equipment_gym), value.gym) { onChange(value.copy(gym = it)) }
            HomeItem.entries.forEach { item ->
                JournalChoice(stringResource(item.label()), item in value.items) { on ->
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
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
