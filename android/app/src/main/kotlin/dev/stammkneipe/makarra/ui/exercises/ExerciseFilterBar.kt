package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseFilters
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.toggleEquipment
import dev.stammkneipe.makarra.model.toggleHome
import dev.stammkneipe.makarra.model.toggleMuscle
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors

/**
 * #363 and #436: compact equipment and muscle filters beside the search field. OR within a category,
 * AND across; the "Ohne Geräte" chip is the temporary home shortcut and never changes the saved
 * `HomeEquipment` or gym. [equipmentFreeAvailable] is false when the catalog carries no
 * `equipment_free` answer yet (old cache or server); then the option is disabled with a refresh hint.
 */
@Composable
fun ExerciseFilterBar(
    filters: ExerciseFilters,
    onFiltersChange: (ExerciseFilters) -> Unit,
    equipmentFreeAvailable: Boolean,
    modifier: Modifier = Modifier,
    onClearFilters: () -> Unit = { onFiltersChange(ExerciseFilters()) },
) {
    Column(modifier.fillMaxWidth()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dash.pad),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            EquipmentFilterMenu(filters, onFiltersChange, equipmentFreeAvailable)
            MuscleFilterMenu(filters, onFiltersChange)
            HomeShortcutChip(filters, onFiltersChange, equipmentFreeAvailable)
            if (!filters.isEmpty) {
                TextButton(
                    onClick = onClearFilters,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text(stringResource(R.string.catalog_filter_clear))
                }
            }
        }
        if (!equipmentFreeAvailable) {
            Text(
                stringResource(R.string.catalog_filter_refresh_hint),
                modifier = Modifier.padding(horizontal = Dash.pad),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class) // FilterChip is still experimental in Material 3.
@Composable
private fun HomeShortcutChip(
    filters: ExerciseFilters,
    onFiltersChange: (ExerciseFilters) -> Unit,
    equipmentFreeAvailable: Boolean,
) {
    FilterChip(
        selected = ExerciseFilters.EquipmentFree in filters.equipment,
        enabled = equipmentFreeAvailable,
        onClick = { if (equipmentFreeAvailable) onFiltersChange(filters.toggleHome()) },
        label = { Text(stringResource(R.string.catalog_filter_no_equipment)) },
        modifier = if (equipmentFreeAvailable) Modifier else Modifier.semantics { disabled() },
        colors = selectedColors(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EquipmentFilterMenu(
    filters: ExerciseFilters,
    onFiltersChange: (ExerciseFilters) -> Unit,
    equipmentFreeAvailable: Boolean,
) {
    var open by remember { mutableStateOf(false) }
    val options =
        remember {
            listOf(ExerciseFilters.EquipmentFree) +
                ExerciseEquipment.entries.filterNot { it == ExerciseFilters.EquipmentFree }
        }
    val regular = filters.equipment - ExerciseFilters.EquipmentFree
    val label =
        if (regular.isEmpty()) {
            stringResource(R.string.catalog_filter_equipment)
        } else {
            val names = mutableListOf<String>()
            for (option in options) {
                if (option in regular) names += stringResource(option.filterLabel())
            }
            val summary = if (names.size == 1) names.single() else names.first() + " +" + (names.size - 1)
            stringResource(R.string.catalog_filter_equipment_value, summary)
        }
    Box {
        FilterChip(
            selected = regular.isNotEmpty(),
            onClick = { open = true },
            label = { Text(label) },
            trailingIcon = {
                Icon(painterResource(R.drawable.ic_expand), contentDescription = null)
            },
            colors = selectedColors(),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                val isFree = option == ExerciseFilters.EquipmentFree
                val enabled = !isFree || equipmentFreeAvailable
                DropdownMenuItem(
                    text = { Text(stringResource(option.filterLabel())) },
                    leadingIcon = {
                        Checkbox(
                            checked = option in filters.equipment,
                            onCheckedChange = null,
                            enabled = enabled,
                        )
                    },
                    modifier = Modifier.semantics { toggleableState = ToggleableState(option in filters.equipment) },
                    enabled = enabled,
                    onClick = {
                        if (enabled) {
                            open = false
                            onFiltersChange(filters.toggleEquipment(option))
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MuscleFilterMenu(
    filters: ExerciseFilters,
    onFiltersChange: (ExerciseFilters) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val label =
        if (filters.muscles.isEmpty()) {
            stringResource(R.string.catalog_filter_muscle)
        } else {
            val names = mutableListOf<String>()
            for (muscle in Muscle.entries) {
                if (muscle in filters.muscles) names += stringResource(muscle.label())
            }
            val summary = if (names.size == 1) names.single() else names.first() + " +" + (names.size - 1)
            stringResource(R.string.catalog_filter_muscle_value, summary)
        }
    Box {
        FilterChip(
            selected = filters.muscles.isNotEmpty(),
            onClick = { open = true },
            label = { Text(label) },
            trailingIcon = {
                Icon(painterResource(R.drawable.ic_expand), contentDescription = null)
            },
            colors = selectedColors(),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Muscle.entries.forEach { muscle ->
                DropdownMenuItem(
                    text = { Text(stringResource(muscle.label())) },
                    modifier = Modifier.semantics { toggleableState = ToggleableState(muscle in filters.muscles) },
                    leadingIcon = {
                        Checkbox(checked = muscle in filters.muscles, onCheckedChange = null)
                    },
                    onClick = {
                        open = false
                        onFiltersChange(filters.toggleMuscle(muscle))
                    },
                )
            }
        }
    }
}

@Composable
private fun selectedColors() =
    FilterChipDefaults.filterChipColors(
        selectedContainerColor = dashColors().kraftFill,
        selectedLabelColor = Color.White,
        selectedLeadingIconColor = Color.White,
        selectedTrailingIconColor = Color.White,
    )
