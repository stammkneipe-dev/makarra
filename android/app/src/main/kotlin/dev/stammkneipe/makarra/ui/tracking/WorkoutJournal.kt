package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.WeightText
import dev.stammkneipe.makarra.model.isCardio
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.effortLabel
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle
import dev.stammkneipe.makarra.ui.training.clock

@Composable
internal fun WorkoutSummary(session: Session.Strength) {
    val workout = session.session
    val sets = workout.exercises.sumOf { it.sets.size + it.warmupSets.size }
    val setCount = pluralStringResource(R.plurals.planning_plan_set_count, sets, sets)
    val width = LocalWindowInfo.current.containerSize.width
    val showPlate = with(LocalDensity.current) { width.toDp() >= MIN_PLATE_WIDTH && fontScale < STACK_SET_TEXT }
    JournalPanel {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorkoutDay(session, Modifier.weight(1f), "${sessionSummary(session)} · $setCount")
            if (showPlate) {
                Image(
                    painterResource(R.drawable.share_plate_mark),
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                )
            }
        }
    }
    workout.notes?.takeIf { it.isNotBlank() }?.let {
        Text(
            it,
            Modifier.padding(top = Dash.pad),
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
        )
    }
}

@Composable
internal fun WorkoutDay(
    session: Session.Strength,
    modifier: Modifier = Modifier,
    summary: String? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
        Text(
            dayTitle(session.performedOn, currentLocale()),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
        )
        if (summary != null) {
            Text(summary, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
        }
        editedOn(session)?.let { Muted(stringResource(R.string.history_edited_on, it)) }
    }
}

@Composable
internal fun ExerciseHeading(
    entry: SessionExercise,
    letter: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
        Text(
            listOfNotNull(letter, entry.exerciseDisplayName).joinToString(" · "),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        entry.notes?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun RecordedExercise(
    entry: SessionExercise,
    letter: String?,
) {
    Column {
        HorizontalDivider()
        ExerciseHeading(entry, letter, Modifier.padding(top = Dash.pad, bottom = Dash.row))
        if (entry.warmupSets.isEmpty() && entry.sets.isEmpty()) {
            Muted(pluralStringResource(R.plurals.planning_plan_set_count, 0, 0))
        }
        val cardio = entry.isCardio
        entry.warmupSets.forEach { RecordedSet(it, cardio) }
        entry.sets.forEach { RecordedSet(it, cardio) }
    }
}

@Composable
internal fun setLabel(
    warmup: Boolean,
    cardio: Boolean,
    number: Int,
): String =
    stringResource(
        when {
            warmup -> R.string.history_warmup_label
            cardio -> R.string.history_interval_label
            else -> R.string.history_set_label
        },
        number,
    )

@Composable
private fun RecordedSet(
    set: SetEntry,
    cardio: Boolean,
) {
    val label = setLabel(set.warmup, cardio, set.setNumber)
    val stacked = LocalDensity.current.fontScale >= STACK_SET_TEXT
    val colors = MaterialTheme.colorScheme
    val figures = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.Bold)
    val done = stringResource(R.string.training_set_done)
    val ink = if (set.warmup) colors.onSurfaceVariant else colors.onSurface
    Column(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { stateDescription = done }
            .padding(vertical = Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
    ) {
        if (stacked) Muted(label)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
        ) {
            if (!stacked) {
                Text(
                    label,
                    Modifier.weight(LABEL_WEIGHT),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            Text(
                setQuantity(set, cardio),
                Modifier.weight(1f),
                textAlign = if (stacked) TextAlign.Start else TextAlign.End,
                style = figures,
                color = ink,
            )
            Text(
                setLoad(set, cardio),
                Modifier.weight(LOAD_WEIGHT),
                textAlign = TextAlign.End,
                style = figures,
                color = ink,
            )
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = null,
                modifier = Modifier.size(Dash.edge),
                tint = if (set.warmup) colors.onSurfaceVariant else colors.primary,
            )
        }
        if (cardio) set.distanceM?.let { Muted(stringResource(R.string.training_cardio_distance, it)) }
        effortLabel(set)?.let { Muted(it) }
    }
}

@Composable
private fun setQuantity(
    set: SetEntry,
    cardio: Boolean,
): String {
    val seconds = set.durationS ?: return stringResource(R.string.history_reps_value, set.reps)
    return if (cardio) clock(seconds) else stringResource(R.string.history_seconds, seconds)
}

@Composable
private fun setLoad(
    set: SetEntry,
    cardio: Boolean,
): String =
    when {
        cardio && set.durationS != null ->
            set.level?.let { stringResource(R.string.training_cardio_level, it) }.orEmpty()
        set.durationS != null && set.weightKg == 0.0 -> ""
        else -> stringResource(R.string.training_kg, WeightText.display(set.weightKg, currentLocale()))
    }

private val MIN_PLATE_WIDTH = 360.dp
private const val LABEL_WEIGHT = 1.5f
private const val LOAD_WEIGHT = 1.25f
private const val STACK_SET_TEXT = 1.4f
