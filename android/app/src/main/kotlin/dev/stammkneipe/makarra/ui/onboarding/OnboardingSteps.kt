package dev.stammkneipe.makarra.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalPanelHeading
import dev.stammkneipe.makarra.ui.JournalTitle
import dev.stammkneipe.makarra.ui.dashColors

private const val LARGE_FREQUENCY_FONT = 1.2f

@Composable
internal fun FrequencyStep(
    selected: Frequency,
    onSelect: (Frequency) -> Unit,
    next: () -> Unit,
) {
    JournalPanel {
        JournalPanelHeading(stringResource(R.string.profile_weekly_goal))
        val width = LocalWindowInfo.current.containerSize.width
        val compact = with(LocalDensity.current) { width.toDp() < 400.dp || fontScale >= LARGE_FREQUENCY_FONT }
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            maxItemsInEachRow = if (compact) 3 else Frequency.entries.size,
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
            verticalArrangement = Arrangement.spacedBy(Dash.row),
        ) {
            Frequency.entries.forEach { option ->
                val active = option == selected
                Box(
                    Modifier
                        .weight(1f)
                        .clip(Dash.controlRadius)
                        .background(if (active) dashColors().kraftFill else dashColors().stepper)
                        .selectable(active, role = Role.RadioButton) { onSelect(option) }
                        .sizeIn(minWidth = Dash.largeTarget, minHeight = Dash.largeTarget)
                        .padding(Dash.unit),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        option.label,
                        style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr),
                        color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                    )
                }
            }
        }
    }
    Text(stringResource(R.string.onboarding_frequency_hint), style = MaterialTheme.typography.bodyLarge)
    PrimaryButton(R.string.onboarding_next, next)
}

@Composable
internal fun BackgroundStep(
    selected: Pair<Experience, Equipment>,
    onExperience: (Experience) -> Unit,
    onEquipment: (Equipment) -> Unit,
    next: () -> Unit,
) {
    Choices(R.string.onboarding_experience, Experience.entries, selected.first, onExperience) { it.label }
    Choices(R.string.onboarding_equipment, Equipment.entries, selected.second, onEquipment) { it.label }
    PrimaryButton(R.string.onboarding_next, next)
}

@Composable
private fun <T> Choices(
    title: Int,
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        JournalTitle(stringResource(title))
        Surface(shape = Dash.cardRadius, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                options.forEachIndexed { index, option ->
                    if (index > 0) {
                        HorizontalDivider(Modifier.padding(horizontal = Dash.pad), color = dashColors().hairline)
                    }
                    val active = option == selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Dash.largeTarget)
                            .selectable(active, role = Role.RadioButton) { onSelect(option) }
                            .padding(horizontal = Dash.pad, vertical = Dash.gap),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
                    ) {
                        RadioButton(selected = active, onClick = null)
                        Text(
                            label(option),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}

private val Frequency.label: String
    @Composable get() =
        stringResource(
            when (this) {
                Frequency.One -> R.string.onboarding_frequency_1
                Frequency.Two -> R.string.onboarding_frequency_2
                Frequency.Three -> R.string.onboarding_frequency_3
                Frequency.Four -> R.string.onboarding_frequency_4
                Frequency.FiveToSix -> R.string.onboarding_frequency_5_6
            },
        )

internal val Experience.label: String
    @Composable get() =
        stringResource(
            when (this) {
                Experience.New -> R.string.onboarding_experience_new
                Experience.UnderAYear -> R.string.onboarding_experience_under_year
                Experience.OverAYear -> R.string.onboarding_experience_over_year
            },
        )

private val Equipment.label: String
    @Composable get() =
        stringResource(
            when (this) {
                Equipment.Gym -> R.string.onboarding_equipment_gym
                Equipment.Dumbbells -> R.string.onboarding_equipment_dumbbells
                Equipment.Home -> R.string.onboarding_equipment_home
            },
        )
