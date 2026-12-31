package dev.stammkneipe.makarra.ui.ai

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.network.CoachOffline
import dev.stammkneipe.makarra.network.CoachStep
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard

private const val HALF_TURN = 180f
private const val DOT_COUNT = 3
private const val DOT_CYCLE_MS = 1200
private const val DIM_DOT = 0.35f

@Composable
internal fun ColumnScope.UserBubble(text: String) {
    Surface(
        Modifier.align(Alignment.End).padding(start = Dash.section),
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(Dash.edge, Dash.edge, Dash.unit, Dash.edge),
    ) {
        Text(
            text,
            Modifier.padding(horizontal = Dash.pad, vertical = Dash.gap),
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
        )
    }
}

@Composable
internal fun CoachSignature(reply: CoachReply) {
    Row(
        Modifier.semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.share_plate_mark), null, Modifier.size(28.dp))
        if (reply.running) {
            TypingStatus(if (reply is CoachReply.Waiting) reply.step else null)
        } else {
            Text(stringResource(R.string.ai_title), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun RowScope.TypingStatus(step: CoachStep?) {
    val typing = stringResource(R.string.ai_typing)
    val hint =
        when (step) {
            null -> null
            CoachStep.Thinking -> stringResource(R.string.ai_thinking)
            CoachStep.Reading -> stringResource(R.string.ai_reading)
        }
    val label = listOfNotNull(typing, hint).joinToString(", ")
    Text(
        typing,
        Modifier.weight(1f, fill = false).clearAndSetSemantics { contentDescription = label },
        style = MaterialTheme.typography.titleMedium,
    )
    TypingDots()
}

@Composable
private fun TypingDots() {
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
    Row(horizontalArrangement = Arrangement.spacedBy(Dash.unit)) {
        repeat(DOT_COUNT) { index ->
            val lit = still || phase.toInt() == index
            Box(
                Modifier
                    .size(7.dp)
                    .alpha(if (lit) 1f else DIM_DOT)
                    .background(if (lit) colors.primary else colors.outline, CircleShape),
            )
        }
    }
}

@Composable
internal fun ErrorNote(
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
    DashCard {
        Row(horizontalArrangement = Arrangement.spacedBy(Dash.gap)) {
            Icon(painterResource(R.drawable.ic_info), null, tint = MaterialTheme.colorScheme.error)
            Text(
                stringResource(copy),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        TextButton(retry, enabled = enabled, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.ai_again))
        }
    }
}

@Composable
internal fun Receipt(
    summary: String,
    decision: CoachDecision,
) {
    var open by remember(summary, decision) { mutableStateOf(false) }
    val copy =
        when (decision) {
            CoachDecision.Saved -> R.string.ai_done
            CoachDecision.Dismissed -> R.string.ai_dismissed
            CoachDecision.Replaced -> R.string.ai_replaced
            CoachDecision.Expired -> R.string.ai_expired
        }
    val label = stringResource(copy)
    val action = stringResource(if (open) R.string.history_less else R.string.history_more_of, label)
    DashCard(
        modifier = Modifier.semantics { onClick(label = action, action = null) },
        onClick = { open = !open },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val icon = if (decision == CoachDecision.Saved) R.drawable.ic_check else R.drawable.ic_info
            Icon(painterResource(icon), null)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Icon(painterResource(R.drawable.ic_expand), null, Modifier.rotate(if (open) HALF_TURN else 0f))
        }
        if (open) Text(summary, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
    }
}
