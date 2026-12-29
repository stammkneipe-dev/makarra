package dev.stammkneipe.makarra.ui.training

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DefaultWatchFlow
import dev.stammkneipe.makarra.model.FloatingAction
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.SetPath
import dev.stammkneipe.makarra.model.Stopwatch
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.floatingAction
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import kotlinx.coroutines.delay
import java.time.Instant

private const val TICK_MILLIS = 250L

/** The one rest-end highlight fades in over this long; reduced motion shows it at once. */
private const val REST_END_FADE_MILLIS = 700

/** From this font scale the timer goes above the action, so neither is cut to its first letters (iOS #313). */
private const val STACK_FONT_SCALE = 1.2f
private const val ACTION_WEIGHT = 1.3f

/**
 * The floating controls under the live list, iOS `BottomBar` in `LiveTrainingView.swift`: the rest countdown or
 * the running stopwatch beside the one button [WorkoutDraft.floatingAction] names. "Training beenden" asks first
 * through [onFinish]. Nothing to show (an empty workout, only warm-ups done, no timer) draws nothing.
 */
@Composable
internal fun LiveBottomBar(
    draft: WorkoutDraft,
    finishing: Boolean,
    onPerform: (FloatingAction) -> Unit,
    onSkipRest: () -> Unit,
    onFinish: () -> Unit,
) {
    val action = draft.floatingAction
    val rest = draft.rest as? RestState.Running
    val stopwatch = draft.stopwatch
    if (action == FloatingAction.None && rest == null && stopwatch == null) return
    val timer: (@Composable (Modifier) -> Unit)? =
        when {
            stopwatch != null -> { modifier -> StopwatchTile(stopwatch, draft, modifier) }
            rest != null -> { modifier -> RestTile(rest, onSkipRest, modifier) }
            else -> null
        }
    val button: (@Composable (Modifier) -> Unit)? =
        if (action == FloatingAction.None) {
            null
        } else {
            { modifier ->
                ActionButton(action, draft, finishing, modifier) {
                    if (action == FloatingAction.Finish) onFinish() else onPerform(action)
                }
            }
        }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
        shadowElevation = Dash.row,
    ) {
        val stacked = LocalDensity.current.fontScale >= STACK_FONT_SCALE
        val padding =
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = EDGE, vertical = GAP)
        if (stacked) {
            Column(padding, verticalArrangement = Arrangement.spacedBy(GAP)) {
                timer?.invoke(Modifier.fillMaxWidth())
                button?.invoke(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                padding,
                horizontalArrangement = Arrangement.spacedBy(GAP),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                timer?.invoke(Modifier.weight(1f))
                button?.invoke(Modifier.weight(ACTION_WEIGHT))
            }
        }
    }
}

@Composable
private fun ActionButton(
    action: FloatingAction,
    draft: WorkoutDraft,
    finishing: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val label =
        when (action) {
            is FloatingAction.CompleteNext -> barLabel(draft, action.path)
            is FloatingAction.StartStopwatch -> barLabel(draft, action.path)
            FloatingAction.StopStopwatch, FloatingAction.Finish, FloatingAction.None -> null
        }
    val title =
        stringResource(
            when (action) {
                is FloatingAction.CompleteNext -> R.string.training_bar_set_done
                is FloatingAction.StartStopwatch -> R.string.training_stopwatch_start
                FloatingAction.StopStopwatch -> R.string.training_stopwatch_stop
                FloatingAction.Finish, FloatingAction.None -> R.string.training_end_workout
            },
        )
    val spoken =
        when (action) {
            is FloatingAction.CompleteNext -> stringResource(R.string.training_complete_label, label.orEmpty())
            is FloatingAction.StartStopwatch -> stringResource(R.string.training_start_label, label.orEmpty())
            FloatingAction.StopStopwatch -> stringResource(R.string.training_stopwatch_stop_bar)
            FloatingAction.Finish, FloatingAction.None -> title
        }
    ProminentButton(
        onClick = onClick,
        enabled = !finishing,
        modifier = modifier.heightIn(min = Dash.largeTarget).semantics { contentDescription = spoken },
    ) {
        if (finishing) {
            CircularProgressIndicator(Modifier.size(Dash.pad), color = Color.White)
        } else {
            Column(Modifier.clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                if (label != null) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** "Bankdrücken · Satz 2", "Rudern · B1", or "Ruderergometer · Intervall 1", as the set row names the set. */
@Composable
private fun barLabel(
    draft: WorkoutDraft,
    path: SetPath,
): String {
    val exercise = draft.exercises[path.exercise]
    val set = exercise.sets[path.set]
    val setName =
        if (set.cardio != null) {
            stringResource(R.string.training_interval_label, path.set + 1)
        } else {
            DefaultWatchFlow.label(path, draft.exercises) ?: setLabel(exercise, set)
        }
    return "${exercise.name} · $setName"
}

/** "Pause" over the countdown, with the skip button. Only the start and the end are a live region (PLAN.md 11). */
@Composable
internal fun RestTile(
    rest: RestState.Running,
    onSkip: () -> Unit,
    modifier: Modifier,
    now: () -> Instant = Instant::now,
) {
    var left by remember(rest) { mutableLongStateOf(secondsLeft(rest, now())) }
    LaunchedEffect(rest) {
        while (left > 0) {
            delay(TICK_MILLIS)
            left = secondsLeft(rest, now())
        }
    }
    val expired = left == 0L
    // One gentle highlight when the countdown ends, then it stays. The duration scale turns it into a
    // static cue under reduced motion, and the target changes only once per rest.
    val highlight by
        animateColorAsState(
            targetValue =
                if (expired) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
            animationSpec = tween(durationMillis = REST_END_FADE_MILLIS),
            label = "rest-end",
        )
    val announce = expired || left == rest.totalSeconds.toLong()
    val time = if (!expired) clock(left.toInt()) else stringResource(R.string.training_notification_rest_end)
    Tile(modifier, color = highlight) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.training_rest_label),
                style = MaterialTheme.typography.labelLarge,
                color =
                    if (expired) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
            )
            Text(
                time,
                Modifier.semantics { if (announce) liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.headlineMedium,
            )
        }
        IconButton(onClick = onSkip, modifier = Modifier.size(TOUCH_TARGET)) {
            Icon(
                painterResource(R.drawable.ic_skip_next),
                contentDescription = stringResource(R.string.training_rest_skip),
            )
        }
    }
}

/** "Stoppuhr" over the time counting up, and the exercise with its target. */
@Composable
private fun StopwatchTile(
    running: Stopwatch,
    draft: WorkoutDraft,
    modifier: Modifier,
    now: () -> Instant = Instant::now,
) {
    var shown by remember(running.startedAt) { mutableLongStateOf(shownSeconds(running.startedAt, now())) }
    LaunchedEffect(running.startedAt) {
        while (true) {
            delay(TICK_MILLIS)
            shown = shownSeconds(running.startedAt, now())
        }
    }
    val name = draft.exercises.firstOrNull { it.id == running.exerciseId }?.name ?: draft.title
    val caption =
        running.targetSeconds?.let { stringResource(R.string.training_stopwatch_target, name, clock(it)) } ?: name
    Tile(modifier) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.training_stopwatch_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(clock(shown.toInt()), style = MaterialTheme.typography.titleLarge)
            Text(
                caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Tile(
    modifier: Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(
        color = color,
        shape = Dash.controlRadius,
        modifier = modifier.heightIn(min = Dash.largeTarget),
    ) {
        Row(
            Modifier.padding(horizontal = GAP, vertical = Dash.unit),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}
