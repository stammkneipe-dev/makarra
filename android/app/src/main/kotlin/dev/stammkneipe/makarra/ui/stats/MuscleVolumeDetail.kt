package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.MuscleSummary
import dev.stammkneipe.makarra.model.MuscleWeek
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.label
import dev.stammkneipe.makarra.ui.planning.currentLocale
import java.time.LocalDate
import java.time.temporal.IsoFields

/** The neutral 10–20 sets reference band of iOS `KraftStats.muscleBand`; not a personal target. */
internal val MUSCLE_BAND = MUSCLE_BAND_LOW..MUSCLE_BAND_HIGH

private const val MUSCLE_BAND_LOW = 10.0
private const val MUSCLE_BAND_HIGH = 20.0
private val CHART_HEIGHT = 140.dp
private const val BAR_FILL = 0.6f
private const val OLDER_ALPHA = 0.45f
private const val BAND_ALPHA = 0.12f
private const val BAND_HEADROOM = 2.0

/** One bar of the muscle chart: the server's sets and tonnage for one ISO week. */
data class MuscleWeekPoint(
    val week: Int,
    val sets: Double,
    val tonnageKg: Int,
)

/** One bar per week, oldest first, as iOS `KraftStats.muscleWeekPoints`. A muscle without a row has 0. */
internal fun muscleWeekPoints(
    weeks: List<MuscleWeek>,
    muscle: Muscle,
): List<MuscleWeekPoint> =
    weeks.map { week ->
        val row = week.muscles.firstOrNull { it.muscle == muscle }
        MuscleWeekPoint(
            week = LocalDate.parse(week.weekStart.iso).get(IsoFields.WEEK_OF_WEEK_BASED_YEAR),
            sets = row?.sets ?: 0.0,
            tonnageKg = row?.tonnageKg ?: 0,
        )
    }

/**
 * The Muskelvolumen card: each row opens the eight-week chart of its muscle, as the iOS rows push
 * `MuscleVolumeDetail`. Here the detail is a bottom sheet over the Kraft tab.
 */
@Composable
internal fun MuscleVolumeCard(
    summaries: List<MuscleSummary>,
    weeks: List<MuscleWeek>,
) {
    var open by rememberSaveable { mutableStateOf<Muscle?>(null) }
    DashCard {
        summaries.forEachIndexed { index, summary ->
            if (index > 0) HorizontalDivider(color = dashColors().hairline)
            MuscleRow(
                summary,
                Modifier.clickable(enabled = weeks.isNotEmpty(), role = Role.Button) { open = summary.muscle },
            )
        }
    }
    open?.let { muscle -> MuscleDetailSheet(muscle, weeks, onPick = { open = it }) { open = null } }
}

@OptIn(ExperimentalMaterial3Api::class) // ModalBottomSheet is still experimental in Material 3.
@Composable
private fun MuscleDetailSheet(
    muscle: Muscle,
    weeks: List<MuscleWeek>,
    onPick: (Muscle) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.padding(horizontal = Dash.edge).padding(bottom = Dash.section),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            Text(stringResource(R.string.stats_muscles_title), style = MaterialTheme.typography.titleLarge)
            MusclePicker(muscle, onPick)
            MuscleDetail(muscleWeekPoints(weeks, muscle), muscle)
        }
    }
}

/** The muscle switch of the detail, a menu of every muscle as iOS `Picker(.menu)`. */
@Composable
private fun MusclePicker(
    muscle: Muscle,
    onPick: (Muscle) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.stats_muscle_picker)
    val name = stringResource(muscle.label())
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.heightIn(min = Dash.touchTarget).semantics { contentDescription = "$title: $name" },
        ) { Text(name) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Muscle.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.label())) },
                    onClick = {
                        expanded = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

/** Bars per week with the grey 10–20 band, the band's caption and this week's tonnage. */
@Composable
internal fun MuscleDetail(
    points: List<MuscleWeekPoint>,
    muscle: Muscle,
) {
    val kraft = dashColors().kraft
    val band = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = BAND_ALPHA)
    val name = stringResource(muscle.label())
    val labels = points.map { stringResource(R.string.stats_week_label, it.week) }
    val locale = currentLocale()
    val counts = points.map { stringResource(R.string.stats_muscle_week_sets, sets(it.sets, locale)) }
    val summary = points.indices.joinToString("; ") { labels[it] + ": " + counts[it] }
    Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(CHART_HEIGHT)
                .semantics { contentDescription = "$name: $summary" },
        ) {
            val top = maxOf(MUSCLE_BAND.endInclusive + BAND_HEADROOM, points.maxOfOrNull { it.sets } ?: 0.0)

            fun y(value: Double) = size.height * (1 - (value / top).toFloat())
            drawRect(
                band,
                topLeft = Offset(0f, y(MUSCLE_BAND.endInclusive)),
                size = Size(size.width, y(MUSCLE_BAND.start) - y(MUSCLE_BAND.endInclusive)),
            )
            val slot = if (points.isEmpty()) size.width else size.width / points.size
            points.forEachIndexed { index, point ->
                val height = size.height - y(point.sets)
                drawRoundRect(
                    color = if (index == points.lastIndex) kraft else kraft.copy(alpha = OLDER_ALPHA),
                    topLeft = Offset(index * slot + slot * (1 - BAR_FILL) / 2, size.height - height),
                    size = Size(slot * BAR_FILL, height),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEach { label ->
                Text(
                    label,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Text(
            stringResource(R.string.stats_muscle_band),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        points.lastOrNull()?.let { current ->
            Text(
                stringResource(R.string.stats_muscle_tonnage, current.tonnageKg),
                Modifier.heightIn(min = Dash.touchTarget / 2),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
