package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Calculators
import dev.stammkneipe.makarra.model.Calculators.Field
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.training.kg

private class Entry(
    val field: Field,
    val text: String,
) {
    val range = field.range
    val value =
        text
            .trim()
            .replace(',', '.')
            .toDoubleOrNull()
            ?.takeIf { it in range }
    val invalid = text.isNotBlank() && value == null
    val label =
        when (field) {
            Field.BodyWeightKg -> R.string.stats_calc_weight
            Field.HeightCm -> R.string.stats_calc_height
            Field.AgeYears -> R.string.stats_calc_age
            Field.LiftKg -> R.string.stats_calc_lift
        }
}

@Composable
internal fun CalculatorCard(
    liftKg: Double?,
    exercise: String? = null,
) {
    var sex by rememberSaveable { mutableStateOf(Calculators.Sex.Male) }
    var weightText by rememberSaveable { mutableStateOf("") }
    var heightText by rememberSaveable { mutableStateOf("") }
    var ageText by rememberSaveable { mutableStateOf("") }
    // Follow late progression data until the first manual edit, including a deliberate clear.
    var overrideLift by rememberSaveable { mutableStateOf<String?>(null) }
    val best = liftKg?.let { kg(it, currentLocale()) }
    val weight = Entry(Field.BodyWeightKg, weightText)
    val lift = Entry(Field.LiftKg, overrideLift ?: best.orEmpty())
    val height = Entry(Field.HeightCm, heightText)
    val age = Entry(Field.AgeYears, ageText)
    Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        CalculatorPair { cell ->
            for (option in Calculators.Sex.entries) {
                val label = if (option == Calculators.Sex.Male) R.string.stats_calc_male else R.string.stats_calc_female
                FilterChip(
                    selected = sex == option,
                    onClick = { sex = option },
                    label = { Text(stringResource(label)) },
                    leadingIcon =
                        if (sex == option) {
                            { Text("✓", Modifier.clearAndSetSemantics {}) }
                        } else {
                            null
                        },
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        ),
                    modifier = cell.semantics { role = Role.RadioButton },
                )
            }
        }
        CalculatorPair { cell ->
            NumberField(weight, cell) { weightText = it }
            NumberField(lift, cell) { overrideLift = it }
        }
        if (best != null) {
            val source =
                listOfNotNull(stringResource(R.string.stats_calc_source), exercise, "$best kg").joinToString(" · ")
            if (lift.text == best) {
                Caption(source)
            } else {
                TextButton(onClick = { overrideLift = null }) {
                    Text(stringResource(R.string.stats_calc_restore) + ": " + source)
                }
            }
        }
        CalculatorPair { cell ->
            NumberField(height, cell) { heightText = it }
            NumberField(age, cell) { ageText = it }
        }
        if (listOf(weight, height, age, lift).any { it.invalid }) {
            Text(stringResource(R.string.stats_calc_check_fields), color = MaterialTheme.colorScheme.error)
        }
        CalculatorResults(sex, weight.value, lift.value, height.value, age.value)
    }
}

@Composable
internal fun CalculatorPair(content: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 280.dp * LocalDensity.current.fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) { content(Modifier.fillMaxWidth()) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) { content(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun NumberField(
    entry: Entry,
    modifier: Modifier,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = entry.text,
        onValueChange = onChange,
        label = { Text(stringResource(entry.label)) },
        isError = entry.invalid,
        supportingText =
            if (entry.invalid) {
                { Text("${entry.range.start.toInt()}–${entry.range.endInclusive.toInt()}") }
            } else {
                null
            },
        singleLine = true,
        shape = Dash.controlRadius,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = if (entry.field == Field.AgeYears) ImeAction.Done else ImeAction.Next,
            ),
        modifier = modifier,
    )
}
