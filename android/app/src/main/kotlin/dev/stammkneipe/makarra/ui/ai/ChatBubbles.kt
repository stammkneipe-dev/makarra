package dev.stammkneipe.makarra.ui.ai

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.network.CoachOffline
import dev.stammkneipe.makarra.network.CoachStep
import dev.stammkneipe.makarra.ui.dashColors

private const val DOT_COUNT = 3
private const val DOT_CYCLE_MS = 1200
private const val DIM_DOT = 0.35f
internal val BUBBLE_WIDTH = 320.dp

@Composable
internal fun ColumnScope.UserBubble(text: String) {
    Surface(
        Modifier.align(Alignment.End).widthIn(max = BUBBLE_WIDTH),
        color = dashColors().kraftFill,
        contentColor = Color.White,
        shape = MaterialTheme.shapes.large,
    ) { Text(text, Modifier.padding(12.dp)) }
}

@Composable
internal fun ColumnScope.CoachBubble(content: @Composable () -> Unit) {
    Surface(
        Modifier.align(Alignment.Start).widthIn(max = BUBBLE_WIDTH),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        // Every surface token is one colour in MakarraTheme; the hairline keeps the bubble visible.
        border = BorderStroke(1.dp, dashColors().hairline),
    ) { Box(Modifier.padding(12.dp)) { content() } }
}

/** The small "KI-Coach" signature above every coach reply. */
@Composable
internal fun CoachSignature() {
    Row(
        Modifier.semantics(mergeDescendants = true) {}.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(28.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_tab_kraft),
                contentDescription = null,
                Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            stringResource(R.string.ai_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Fixed-size dots until the first visible text; a `status` step only changes what TalkBack reads. */
@Composable
internal fun ColumnScope.TypingDots(step: CoachStep?) {
    val typing = stringResource(R.string.ai_typing)
    val hint =
        when (step) {
            null -> null
            CoachStep.Thinking -> stringResource(R.string.ai_thinking)
            CoachStep.Reading -> stringResource(R.string.ai_reading)
        }
    val label = listOfNotNull(typing, hint).joinToString(", ")
    val resolver = LocalContext.current.contentResolver
    val still = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    val phase =
        if (still) {
            0f
        } else {
            val transition = rememberInfiniteTransition(label = "dots")
            val value by transition.animateFloat(
                0f,
                DOT_COUNT.toFloat(),
                infiniteRepeatable(tween(DOT_CYCLE_MS, easing = LinearEasing)),
                label = "dot",
            )
            value
        }
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.align(Alignment.Start).semantics { contentDescription = label },
        color = MaterialTheme.colorScheme.surface,
        shape = CircleShape,
        border = BorderStroke(1.dp, dashColors().hairline),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            repeat(DOT_COUNT) { index ->
                val lit = still || phase.toInt() == index
                Box(
                    Modifier
                        .size(8.dp)
                        .alpha(if (lit) 1f else DIM_DOT)
                        .background(if (lit) colors.primary else colors.outline, CircleShape),
                )
            }
        }
    }
}

@Composable
internal fun ColumnScope.ErrorNote(
    reason: CoachOffline,
    enabled: Boolean,
    retry: () -> Unit,
) {
    val copy =
        when (reason) {
            CoachOffline.DailyLimit -> R.string.ai_error_daily
            CoachOffline.ProviderLimit -> R.string.ai_error_busy
            CoachOffline.ProviderError -> R.string.ai_error_down
        }
    Surface(
        Modifier.align(Alignment.Start).widthIn(max = BUBBLE_WIDTH),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(start = 12.dp, top = 12.dp, end = 4.dp)) {
            Text(stringResource(copy), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            val colors = ButtonDefaults.textButtonColors(contentColor = dashColors().kraft)
            TextButton(retry, enabled = enabled, colors = colors) {
                Text(stringResource(R.string.ai_again))
            }
        }
    }
}

/** A retired card: one line, the summary behind a tap. */
@Composable
internal fun ColumnScope.Receipt(
    summary: String,
    decision: CoachDecision,
) {
    var open by remember { mutableStateOf(false) }
    val copy =
        when (decision) {
            CoachDecision.Saved -> R.string.ai_done
            CoachDecision.Dismissed -> R.string.ai_dismissed
            CoachDecision.Replaced -> R.string.ai_replaced
            CoachDecision.Expired -> R.string.ai_expired
        }
    Surface(
        { open = !open },
        Modifier.align(Alignment.Start).widthIn(max = BUBBLE_WIDTH),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, dashColors().hairline),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(copy),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (open) Text(summary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
