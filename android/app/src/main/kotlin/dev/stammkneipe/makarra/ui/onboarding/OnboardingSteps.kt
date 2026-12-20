package dev.stammkneipe.makarra.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors

@Composable
internal fun FrequencyStep(
    selected: Frequency,
    onSelect: (Frequency) -> Unit,
    next: () -> Unit,
) {
    Choices(Frequency.entries, selected, onSelect) { it.label }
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
    SubHeading(R.string.onboarding_experience)
    Choices(Experience.entries, selected.first, onExperience) { it.label }
    SubHeading(R.string.onboarding_equipment)
    Choices(Equipment.entries, selected.second, onEquipment) { it.label }
    PrimaryButton(R.string.onboarding_next, next)
}

@Composable
internal fun SubHeading(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )
}

/** One choice of several, as chips that wrap at a big font scale; TalkBack reads them as radio buttons. */
@Composable
private fun <T> Choices(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
) {
    FlowRow(
        Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option), style = MaterialTheme.typography.bodyLarge) },
                colors = choiceColors(),
                modifier = Modifier.heightIn(min = Dash.touchTarget).semantics { role = Role.RadioButton },
            )
        }
    }
}

/**
 * Selected is the brand fill of [dev.stammkneipe.makarra.ui.ProminentButton] with white text
 * (#C4411A on white is 5.1:1 in both themes); unselected keeps the Material default.
 */
@Composable
private fun choiceColors() =
    FilterChipDefaults.filterChipColors(
        selectedContainerColor = dashColors().kraftFill,
        selectedLabelColor = Color.White,
    )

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

/** Keeps a step's paragraphs together under the step heading. */
@Composable
internal fun Paragraphs(vararg texts: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        texts.forEach { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge) }
    }
}
