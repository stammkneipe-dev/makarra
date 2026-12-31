package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.PlateColorKey
import dev.stammkneipe.makarra.model.PlateSettings
import dev.stammkneipe.makarra.model.Plates
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.Stepper
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.training.PlateBar
import dev.stammkneipe.makarra.ui.training.kg
import dev.stammkneipe.makarra.ui.training.plateCanvasColor

/** Bar weight, enabled plates and colors are saved as one profile patch (ADR-029). */
@Composable
internal fun PlatesSettingsItem(
    profile: Profile,
    saved: Boolean,
    onSave: (PlateSettings) -> Unit,
) {
    val savedPlates = profile.plateSettings()
    var current by remember(savedPlates) { mutableStateOf(savedPlates) }
    Header(R.string.settings_plates_title)
    val locale = currentLocale()
    val barValue = stringResource(R.string.training_kg, kg(current.barKg, locale))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlateBar(current.enabledPlatesKg, current, height = 36.dp, maxWidth = 220.dp)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
            verticalArrangement = Arrangement.spacedBy(Dash.row),
        ) {
            Text(
                stringResource(R.string.settings_bar_weight),
                Modifier.semantics { stateDescription = barValue },
                style = MaterialTheme.typography.titleMedium,
            )
            Stepper(
                kg(current.barKg, locale),
                stringResource(R.string.settings_target_less) to stringResource(R.string.settings_target_more),
                canDecrease = current.barKg > PlateBarWeight.RANGE.start,
                canIncrease = current.barKg < PlateBarWeight.RANGE.endInclusive,
            ) { step ->
                current = current.copy(barKg = PlateBarWeight.step(current.barKg, step))
            }
        }
        HorizontalDivider(color = dashColors().hairline)
        for (plate in Plates.ALL_PLATES) {
            PlateRow(plate, current) { updated -> current = updated }
        }
        TextButton(
            onClick = { current = current.copy(plateColors = emptyMap()) },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.settings_standard_colors)) }
        Text(
            stringResource(R.string.settings_plates_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ProminentButton(
            onClick = { onSave(current) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            val unchanged = saved && current == savedPlates
            Text(stringResource(if (unchanged) R.string.settings_saved else R.string.settings_save))
        }
    }
}

@Composable
private fun PlateRow(
    plate: Double,
    settings: PlateSettings,
    onChange: (PlateSettings) -> Unit,
) {
    val key = settings.colorKeyFor(plate)
    val colorLabel = stringResource(R.string.settings_plate_color_for, kg(plate, currentLocale()), plateColorName(key))
    val weight = stringResource(R.string.training_kg, kg(plate, currentLocale()))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
        Text(weight, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        PlateColorChoice(key, colorLabel) { choice ->
            onChange(settings.withColor(plate, choice))
        }
        Switch(
            modifier = Modifier.semantics { contentDescription = weight },
            checked = settings.enabledPlatesKg.contains(plate),
            onCheckedChange = { on ->
                val enabled =
                    if (on) {
                        (settings.enabledPlatesKg + plate).distinct().sortedDescending()
                    } else {
                        settings.enabledPlatesKg.filter { it != plate }
                    }
                onChange(settings.copy(enabledPlatesKg = enabled))
            },
        )
    }
}

@Composable
private fun PlateColorChoice(
    selected: PlateColorKey,
    label: String,
    onChoice: (PlateColorKey) -> Unit,
) {
    var open by androidx.compose.runtime.remember { mutableStateOf(false) }
    val dark = isSystemInDarkTheme()
    Box {
        TextButton(
            onClick = { open = true },
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label },
        ) {
            Box(
                Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(plateCanvasColor(selected, dark)),
            )
            Text(plateColorName(selected), Modifier.padding(start = 8.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (choice in PlateColorKey.entries) {
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(plateCanvasColor(choice, dark)),
                            )
                            Text(plateColorName(choice), Modifier.padding(start = 8.dp))
                        }
                    },
                    onClick = {
                        onChoice(choice)
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
private fun plateColorName(key: PlateColorKey): String =
    stringResource(
        when (key) {
            PlateColorKey.Red -> R.string.plate_color_red
            PlateColorKey.Blue -> R.string.plate_color_blue
            PlateColorKey.Yellow -> R.string.plate_color_yellow
            PlateColorKey.Green -> R.string.plate_color_green
            PlateColorKey.White -> R.string.plate_color_white
            PlateColorKey.Black -> R.string.plate_color_black
            PlateColorKey.Silver -> R.string.plate_color_silver
            PlateColorKey.Orange -> R.string.plate_color_orange
            PlateColorKey.Purple -> R.string.plate_color_purple
        },
    )
