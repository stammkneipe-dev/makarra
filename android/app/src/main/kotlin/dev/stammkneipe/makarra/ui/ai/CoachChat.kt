package dev.stammkneipe.makarra.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.sp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import kotlinx.coroutines.launch

private const val FOLLOW_SLACK = 48

@Composable
internal fun Chat(
    model: CoachUi,
    finish: () -> Unit,
) {
    val view = LocalView.current
    LaunchedEffect(model.finished) {
        model.finished?.let {
            view.announceForAccessibility(it)
            model.announced()
        }
    }
    Column {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                model.chat.turns.isNotEmpty() -> ConversationHistory(model, finish)
                model.busy -> CoachLoading()
                else -> ConversationStarters(model)
            }
        }
        Composer(model)
    }
}

@Composable
private fun BoxScope.ConversationHistory(
    model: CoachUi,
    finish: () -> Unit,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var follow by remember { mutableStateOf(true) }
    // A reply may grow while someone reads an earlier turn. Only follow from the bottom.
    LaunchedEffect(scroll) {
        var previous = scroll.value
        snapshotFlow { scroll.value to scroll.maxValue }.collect { (value, max) ->
            if (value < previous) follow = false
            if (value >= max - FOLLOW_SLACK) follow = true
            previous = value
        }
    }
    LaunchedEffect(scroll.maxValue) { if (follow) scroll.scrollTo(scroll.maxValue) }
    val chat = model.chat
    LaunchedEffect(chat.last?.id) {
        follow = true
        scroll.scrollTo(scroll.maxValue)
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(vertical = Dash.pad),
        verticalArrangement = Arrangement.spacedBy(Dash.section),
    ) {
        chat.turns.forEach { turn ->
            key(turn.id) { Exchange(turn, model, turn.id == chat.last?.id, finish) }
        }
    }
    if (!follow) {
        SmallFloatingActionButton(
            {
                follow = true
                scope.launch { scroll.animateScrollTo(scroll.maxValue) }
            },
            Modifier.align(Alignment.BottomCenter).padding(bottom = Dash.row),
            containerColor = MaterialTheme.colorScheme.onSurface,
            contentColor = MaterialTheme.colorScheme.surface,
        ) { Icon(painterResource(R.drawable.ic_move_down), stringResource(R.string.ai_latest)) }
    }
}

@Composable
private fun Exchange(
    turn: CoachTurn,
    model: CoachUi,
    last: Boolean,
    finish: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        if (turn.message.isNotEmpty()) UserBubble(turn.message)
        when (val reply = turn.reply) {
            is CoachReply.Failed -> if (last) ErrorNote(reply.reason, !model.busy, model::retry)
            is CoachReply.Waiting -> CoachSignature(reply)
            is CoachReply.Streaming -> CoachAnswer(reply, reply.text)
            is CoachReply.Answered -> {
                CoachAnswer(reply, reply.text)
                reply.card?.let { Confirmation(it, model, finish) }
            }
            is CoachReply.Resolved -> {
                CoachAnswer(reply, reply.text)
                Receipt(reply.summary, reply.decision)
            }
        }
    }
}

@Composable
private fun CoachAnswer(
    reply: CoachReply,
    text: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        CoachSignature(reply)
        val message = text.ifEmpty { stringResource(R.string.ai_card_prompt) }
        Text(
            remember(message) { coachMarkdown(message) },
            style =
                MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 17.sp,
                    lineHeight = 25.sp,
                    textDirection = TextDirection.Content,
                ),
        )
    }
}
