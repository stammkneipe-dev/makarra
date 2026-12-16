package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Calculators
import dev.stammkneipe.makarra.ui.Dash
import java.util.Locale
import kotlin.math.ceil

private const val PERCENT = 100
private const val FFMI_AXIS = 30
private const val BMI_AXIS = 40
private const val DECADE = 10

// CDC adult BMI categories: https://www.cdc.gov/bmi/adult-calculator/bmi-categories.html
private const val ADULT = 20
private const val HEALTHY = 18.5
private const val OVERWEIGHT = 25.0
private const val OBESITY = 30.0

@Composable
private fun display(
    value: Double,
    format: String = "%.1f",
): String = String.format(LocalConfiguration.current.locales[0] ?: Locale.GERMAN, format, Calculators.round2(value))

@Composable
internal fun CalculatorResults(
    sex: Calculators.Sex,
    weight: Double?,
    lift: Double?,
    height: Double?,
    age: Double?,
) {
    if (weight != null && lift != null) {
        StrengthScores(weight, lift, sex)
    } else {
        Caption(stringResource(R.string.stats_calc_strength_hint))
    }
    if (weight == null || height == null) {
        Caption(stringResource(R.string.stats_calc_body_hint))
        return
    }
    val bmi = Calculators.bmi(weight, height)
    if (age != null) {
        val fat = Calculators.bodyFatPercent(bmi, age, sex)
        val ffmi = Calculators.ffmi(weight, height, fat)
        val normalized = Calculators.normalizedFfmi(ffmi, height)
        Metric(R.string.stats_calc_body_fat, "${display(fat)} %", stringResource(R.string.stats_calc_fat_estimate)) {
            Scale(fat, PERCENT)
        }
        Metric(R.string.stats_calc_ffmi, display(ffmi), stringResource(R.string.stats_calc_lean)) {
            Scale(ffmi, FFMI_AXIS)
        }
        val label = stringResource(R.string.stats_calc_normalized)
        val value = display(normalized)
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$label, $value, FFMI" },
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
        ) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
        HorizontalDivider()
    } else {
        Caption(stringResource(R.string.stats_calc_age_hint))
    }
    Bmi(bmi, age)
    Caption(stringResource(R.string.stats_calc_note))
}

@Composable
private fun StrengthScores(
    weight: Double,
    lift: Double,
    sex: Calculators.Sex,
) {
    Column(
        Modifier.background(MaterialTheme.colorScheme.primaryContainer, Dash.cardRadius).padding(Dash.gap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        CalculatorPair { cell ->
            Score(R.string.stats_calc_wilks, "1994", Calculators.wilks(lift, weight, sex), cell)
            Score(R.string.stats_calc_dots, "2019", Calculators.dots(lift, weight, sex), cell)
        }
        val multiple = display(lift / weight, "%.2f")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            Barbell()
            Text(stringResource(R.string.stats_calc_ratio, multiple), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun Barbell() {
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    Canvas(Modifier.width(26.dp).height(18.dp)) {
        val unit = 3.dp.toPx()
        drawLine(ink, Offset(0f, center.y), Offset(size.width, center.y), unit, StrokeCap.Round)
        for (inset in listOf(unit, 2 * unit)) {
            val half = Offset(0f, inset)
            for (x in listOf(inset, size.width - inset)) {
                val plate = Offset(x, center.y)
                drawLine(ink, plate - half, plate + half, unit, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun Score(
    name: Int,
    year: String,
    score: Double,
    modifier: Modifier,
) {
    val title = "${stringResource(name)} · $year"
    val value = display(score)
    val points = stringResource(R.string.stats_calc_score, value)
    Column(
        modifier.clearAndSetSemantics { contentDescription = "$title, $points" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Text(
            value,
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun Bmi(
    bmi: Double,
    age: Double?,
) {
    val adult = age != null && age >= ADULT
    val thresholds = if (adult) listOf(HEALTHY, OVERWEIGHT, OBESITY) else emptyList()
    val category =
        when {
            !adult -> R.string.stats_calc_adult
            bmi < HEALTHY -> R.string.stats_calc_under
            bmi < OVERWEIGHT -> R.string.stats_calc_normal
            bmi < OBESITY -> R.string.stats_calc_over
            else -> R.string.stats_calc_obesity
        }
    val context = stringResource(category) + if (adult) " · CDC" else ""
    Metric(R.string.stats_calc_bmi, display(bmi), context) {
        Scale(bmi, BMI_AXIS, thresholds)
    }
}

@Composable
private fun Metric(
    title: Int,
    value: String,
    detail: String,
    scale: @Composable () -> Unit = {},
) {
    val label = stringResource(title)
    Column(Modifier.clearAndSetSemantics { contentDescription = "$label, $value, $detail" }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Caption(detail)
            }
            Text(value, style = MaterialTheme.typography.headlineSmall)
        }
        scale()
    }
}

@Composable
internal fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Numeric ruler, not a goal. Expand for outliers; only adult BMI has category breaks. */
@Composable
private fun Scale(
    value: Double,
    axis: Int,
    breaks: List<Double> = emptyList(),
) {
    val end = maxOf(axis, ceil(value / DECADE).toInt() * DECADE)
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
        Caption("0")
        Canvas(Modifier.weight(1f).height(18.dp)) {
            val radius = 6.dp.toPx()
            val width = size.width - 2 * radius

            fun at(n: Double) = Offset(radius + width * (n / end).toFloat(), center.y)

            val marker = at(value)
            drawLine(colors.outlineVariant, at(0.0), at(end.toDouble()), radius, StrokeCap.Round)
            drawLine(colors.primary, at(0.0), marker, radius, StrokeCap.Round)
            for (limit in breaks) {
                val tick = Offset(0f, radius)
                drawLine(colors.onSurface, at(limit) - tick, at(limit) + tick, 2.dp.toPx())
            }
            drawCircle(colors.onSurface, radius, marker)
            drawCircle(colors.surface, radius / 2, marker)
        }
        Caption(if (axis == PERCENT) "$end %" else "$end")
    }
}
