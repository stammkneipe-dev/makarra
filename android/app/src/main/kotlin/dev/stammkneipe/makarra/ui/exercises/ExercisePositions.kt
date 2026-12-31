package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors
import kotlinx.coroutines.delay

private const val FRAME_MS = 1_200L
private const val FADE_MS = 250
private const val IMAGE_ASPECT = 4f / 3f

/** Like iOS PositionAnimation, keep decoded positions mounted. Never cycle through failed loads. */
@Composable
internal fun ExercisePositions(exercise: Exercise) {
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val motion = (scale?.scaleFactor ?: 1f) > 0f
    val ready = remember(exercise.id, exercise.imageCount) { mutableStateListOf<Int>() }
    val failed = remember(exercise.id, exercise.imageCount) { mutableStateListOf<Int>() }
    if (failed.size == exercise.imageCount) return
    var paused by rememberSaveable(exercise.id) { mutableStateOf(false) }
    var frame by rememberSaveable(exercise.id) { mutableIntStateOf(0) }
    val frames = ready.sorted()
    val playing = motion && frames.size > 1
    val visible = visibleFrame(motion, frame, frames)
    if (playing && !paused) {
        LaunchedEffect(exercise.id, frames) {
            while (true) {
                delay(FRAME_MS)
                frame = nextFrame(frames, frame)
            }
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(IMAGE_ASPECT)
            .clip(Dash.controlRadius)
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (ready.isEmpty()) CircularProgressIndicator(Modifier.align(Alignment.Center))
        repeat(exercise.imageCount) { index ->
            key(exercise.id, index) {
                PositionFrame(exercise, index, visible == index && index in ready) { loaded ->
                    recordLoad(index, loaded, ready, failed)
                }
            }
        }
        if (playing) {
            PlaybackButton(paused, Modifier.align(Alignment.BottomEnd)) { paused = !paused }
        }
    }
}

private fun visibleFrame(
    motion: Boolean,
    frame: Int,
    frames: List<Int>,
): Int = if (motion && frame in frames) frame else frames.firstOrNull() ?: 0

private fun nextFrame(
    frames: List<Int>,
    frame: Int,
): Int = frames[(frames.indexOf(frame) + 1) % frames.size]

private fun recordLoad(
    index: Int,
    loaded: Boolean,
    ready: MutableList<Int>,
    failed: MutableList<Int>,
) {
    val results = if (loaded) ready else failed
    if (index !in results) results.add(index)
}

@Composable
private fun PositionFrame(
    exercise: Exercise,
    index: Int,
    visible: Boolean,
    onResult: (Boolean) -> Unit,
) {
    val alpha = animateFloatAsState(if (visible) 1f else 0f, tween(FADE_MS), label = "position")
    AsyncImage(
        model = exercise.imageUrl(index),
        contentDescription =
            if (visible) {
                stringResource(R.string.catalog_image, index + 1, exercise.imageCount)
            } else {
                null
            },
        onError = { onResult(false) },
        onSuccess = { onResult(true) },
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value },
    )
}

@Composable
private fun PlaybackButton(
    paused: Boolean,
    modifier: Modifier,
    toggle: () -> Unit,
) {
    FilledIconButton(
        onClick = toggle,
        modifier = modifier.padding(8.dp),
        colors =
            IconButtonDefaults.filledIconButtonColors(
                containerColor = dashColors().kraftFill,
                contentColor = Color.White,
            ),
    ) {
        Icon(
            painterResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause),
            stringResource(if (paused) R.string.catalog_play else R.string.catalog_pause),
        )
    }
}
