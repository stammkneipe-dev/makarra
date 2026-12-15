package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Calculators
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.training.kg
import java.util.Locale

/**
 * The compact calculator next to e1RM (issue #290): body data in, BMI, body fat, FFMI, Wilks and
 * DOTS out. The math is [Calculators], the shared port of `src/domain/one-rep-max.ts`.
 */
@Composable
internal fun CalculatorCard(liftKg: Double?) {
    var male by rememberSaveable { mutableStateOf(true) }
    var weightText by rememberSaveable { mutableStateOf("") }
    var heightText by rememberSaveable { mutableStateOf("") }
    var ageText by rememberSaveable { mutableStateOf("") }
    var liftText by rememberSaveable(liftKg) { mutableStateOf(liftKg?.let { kg(it) } ?: "") }

    val inputs = inputs(male, weightText, heightText, ageText, liftText)
    val result = inputs?.let(Calculators::calculate)
    val invalid = (result as? Calculators.Result.Invalid)?.fields?.toSet().orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        SexChips(male) { male = it }
        Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            NumberField(
                weightText,
                { weightText = it },
                R.string.stats_calc_weight,
                Calculators.Field.BodyWeightKg in invalid,
                Modifier.weight(1f),
            )
            NumberField(
                heightText,
                { heightText = it },
                R.string.stats_calc_height,
                Calculators.Field.HeightCm in invalid,
                Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            NumberField(
                ageText,
                { ageText = it },
                R.string.stats_calc_age,
                Calculators.Field.AgeYears in invalid,
                Modifier.weight(1f),
            )
            NumberField(
                liftText,
                { liftText = it },
                R.string.stats_calc_lift,
                Calculators.Field.LiftKg in invalid,
                Modifier.weight(1f),
            )
        }
        Results(result)
        Text(
            stringResource(R.string.stats_calc_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: Int,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(label)) },
        isError = isError,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

@Composable
private fun Results(result: Calculators.Result?) {
    when (result) {
        null ->
            Text(
                stringResource(R.string.stats_calc_fill_all),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        is Calculators.Result.Invalid ->
            Text(
                stringResource(R.string.stats_calc_check_fields),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        is Calculators.Result.Ok -> {
            ResultRow(R.string.stats_calc_bmi, display(result.bmi))
            ResultRow(R.string.stats_calc_body_fat, "${display(result.bodyFatPercent)} %")
            ResultRow(R.string.stats_calc_ffmi, display(result.ffmi))
            ResultRow(R.string.stats_calc_ffmi_normalized, display(result.normalizedFfmi))
            ResultRow(R.string.stats_calc_wilks, display(result.wilks))
            ResultRow(R.string.stats_calc_dots, display(result.dots))
        }
    }
}

@Composable
private fun ResultRow(
    label: Int,
    value: String,
) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Every field parsed, or null while one is empty or not a number. */
private fun inputs(
    male: Boolean,
    weightText: String,
    heightText: String,
    ageText: String,
    liftText: String,
): Calculators.Inputs? {
    val weight = number(weightText)
    val height = number(heightText)
    val age = number(ageText)
    val lift = number(liftText)
    return when {
        weight == null -> null
        height == null -> null
        age == null -> null
        lift == null -> null
        else ->
            Calculators.Inputs(
                sex = if (male) Calculators.Sex.Male else Calculators.Sex.Female,
                ageYears = age,
                bodyWeightKg = weight,
                heightCm = height,
                liftKg = lift,
            )
    }
}

@Composable
private fun SexChips(
    male: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
        FilterChip(
            selected = male,
            onClick = { onChange(true) },
            label = { Text(stringResource(R.string.stats_calc_male)) },
            modifier = Modifier.weight(1f),
        )
        FilterChip(
            selected = !male,
            onClick = { onChange(false) },
            label = { Text(stringResource(R.string.stats_calc_female)) },
            modifier = Modifier.weight(1f),
        )
    }
}

private fun number(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

private fun display(value: Double): String = String.format(Locale.getDefault(), "%.1f", value)
