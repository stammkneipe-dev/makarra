package dev.stammkneipe.makarra.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import kotlinx.coroutines.delay

/** How long a load may take before its skeleton shows: a faster load never flashes one. */
const val SKELETON_DELAY_MS = 250L

private const val MIN_ALPHA = 0.06f
private const val MAX_ALPHA = 0.14f
private const val STATIC_ALPHA = 0.1f
private const val PULSE_MS = 900

/**
 * True only after [loading] lasted [delayMillis]: the skeleton is cancelled when the data arrives
 * first. [loading] false hides it at once, so cached content is never covered by a skeleton.
 */
@Composable
fun rememberSkeletonVisible(
    loading: Boolean,
    delayMillis: Long = SKELETON_DELAY_MS,
): Boolean {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (!loading) {
            visible = false
            return@LaunchedEffect
        }
        delay(delayMillis)
        visible = true
    }
    return loading && visible
}

/**
 * The single TalkBack node of a skeleton group: it says "Wird geladen" once (polite live region) and
 * hides the placeholder shapes, which are not interactive and carry no text of their own.
 */
@Composable
fun SkeletonGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val label = stringResource(R.string.skeleton_loading)
    Column(
        modifier.clearAndSetSemantics {
            contentDescription = label
            liveRegion = LiveRegionMode.Polite
        },
        content = content,
    )
}

/** One placeholder block; the pulse is a slow alpha, or a still tone when animations are off. */
@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(6.dp),
) {
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = pulseAlpha())))
}

/** A text placeholder: [widthFraction] of the row, [height] tall. */
@Composable
fun SkeletonLine(
    widthFraction: Float = 1f,
    height: Dp = 14.dp,
    modifier: Modifier = Modifier,
) {
    SkeletonBlock(modifier.fillMaxWidth(widthFraction).height(height))
}

/** A round placeholder for rings, avatars, and day dots. */
@Composable
fun SkeletonCircle(
    size: Dp,
    modifier: Modifier = Modifier,
) {
    SkeletonBlock(modifier.size(size), CircleShape)
}

@Composable
private fun pulseAlpha(): Float {
    // "Remove animations" and a zero animator scale both mean a still skeleton.
    if (!ValueAnimator.areAnimatorsEnabled()) return STATIC_ALPHA
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by
        transition.animateFloat(
            initialValue = MIN_ALPHA,
            targetValue = MAX_ALPHA,
            animationSpec = infiniteRepeatable(tween(PULSE_MS, easing = LinearEasing), RepeatMode.Reverse),
            label = "skeletonAlpha",
        )
    return alpha
}
