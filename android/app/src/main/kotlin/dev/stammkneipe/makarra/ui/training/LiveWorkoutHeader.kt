package dev.stammkneipe.makarra.ui.training

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.doneSetCount
import dev.stammkneipe.makarra.model.openSetCount
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveWorkoutHeader(
    draft: WorkoutDraft,
    finishing: Boolean,
    options: LiveScreenOptions,
    choices: WorkoutOptionChoices,
    onAddExercise: () -> Unit,
) {
    Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
        // iOS LiveTrainingView: the options menu leads, "Übung hinzufügen" trails.
        TopAppBar(
            title = {
                Text(
                    draft.title,
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                WorkoutOptionsMenu(
                    draft = draft,
                    enabled = !finishing,
                    options = options,
                    choices = choices,
                )
            },
            actions = {
                FilledIconButton(
                    onClick = onAddExercise,
                    enabled = !finishing,
                    modifier = Modifier.padding(end = Dash.gap).size(Dash.touchTarget),
                    colors =
                        IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.onSurface,
                            contentColor = MaterialTheme.colorScheme.surface,
                        ),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_add),
                        contentDescription = stringResource(R.string.training_add_exercise),
                    )
                }
            },
        )
        WorkoutProgress(draft)
    }
}

@Composable
private fun WorkoutProgress(draft: WorkoutDraft) {
    val done = draft.doneSetCount
    val total = done + draft.openSetCount
    if (total == 0) return
    val fraction by animateFloatAsState(
        targetValue = done.toFloat() / total,
        animationSpec = tween(SET_TRANSITION_MS),
        label = "workout progress",
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Dash.edge).padding(bottom = Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.weight(1f).height(6.dp).clearAndSetSemantics {},
            color = dashColors().kraft,
            trackColor = dashColors().hairline,
            drawStopIndicator = {},
        )
        Text(
            stringResource(R.string.training_set_progress, done, total),
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
