package dev.stammkneipe.makarra.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.network.AiAnswers
import dev.stammkneipe.makarra.network.AiProvider
import dev.stammkneipe.makarra.network.CoachApi
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.LocalProfileAccess
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.onboarding.ProgramAnswers
import dev.stammkneipe.makarra.ui.onboarding.label
import kotlinx.coroutines.launch

internal val LocalAiApi = staticCompositionLocalOf<CoachApi?> { null }
private const val MESSAGE_LIMIT = 1000
private const val FOLLOW_SLACK = 48

@Composable
internal fun AiEntry(
    answers: ProgramAnswers? = null,
    preferences: String = "",
    kickoff: Boolean = false,
    finish: () -> Unit = {},
) {
    val api = LocalAiApi.current ?: return
    var open by remember { mutableStateOf(false) }
    if (answers == null && !kickoff) {
        TextButton(onClick = { open = true }) { Text(stringResource(R.string.ai_title)) }
    } else {
        ProminentButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.ai_plan_with))
        }
    }
    if (open) {
        Dialog({ open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val scope = rememberCoroutineScope()
            val suggestion =
                listOfNotNull(stringResource(R.string.ai_suggest), answers?.experience?.label, preferences.trim())
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
            val model =
                remember(api) {
                    val context =
                        if (kickoff) {
                            null
                        } else {
                            answers?.let {
                                AiAnswers(it.frequency.weeklyTarget, it.equipment.name, it.frequency.weeklyTarget)
                            }
                        }
                    AiModel(api, scope, if (kickoff) "" else suggestion, context, kickoff)
                }
            LaunchedEffect(model) { model.load() }
            AiScreen(model, close = { open = false }, finish = finish)
        }
    }
}

@Composable
internal fun AiScreen(
    model: CoachUi,
    close: (() -> Unit)?,
    finish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxSize()) {
        Column(Modifier.imePadding().padding(Dash.edge)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ai_title),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                AiMenu(model)
                // As a tab root the chat has no close but keeps the profile entry beside the menu.
                if (close == null) LocalProfileAccess.current?.invoke()
                if (close != null) TextButton(close) { Text(stringResource(R.string.ai_close)) }
            }
            when (val phase = model.phase) {
                AiPhase.Loading -> CircularProgressIndicator()
                AiPhase.Offline -> Offline(model)
                is AiPhase.Consent -> Consent(model, phase.provider)
                AiPhase.Chat -> Chat(model, finish)
            }
        }
    }
}

@Composable
private fun AiMenu(model: CoachUi) {
    var show by remember { mutableStateOf(false) }
    TextButton({ show = true }, enabled = !model.busy) { Text(stringResource(R.string.ai_policy)) }
    DropdownMenu(show, { show = false }) {
        DropdownMenuItem({ Text(stringResource(R.string.ai_erase)) }, {
            show = false
            model.clear(false)
        })
        DropdownMenuItem({ Text(stringResource(R.string.ai_revoke)) }, {
            show = false
            model.clear(true)
        })
    }
}

@Composable
private fun Offline(model: CoachUi) {
    val browser = LocalUriHandler.current
    Text(stringResource(R.string.ai_offline), Modifier.padding(vertical = Dash.section))
    ProminentButton({ browser.openWebPage("https://makarra.stammkneipe.dev/mcp-setup") }) {
        Text(stringResource(R.string.ai_mcp))
    }
    TextButton(model::load, enabled = !model.busy) { Text(stringResource(R.string.ai_retry)) }
}

@Composable
private fun Consent(
    model: CoachUi,
    provider: AiProvider,
) {
    val browser = LocalUriHandler.current
    Column(Modifier.verticalScroll(rememberScrollState())) {
        TextButton({ browser.openWebPage(provider.privacy) }) { Text("${provider.name} · ${provider.region}") }
        Text(stringResource(R.string.ai_disclosure))
        if (provider.zdr) Text(stringResource(R.string.ai_zdr), Modifier.padding(top = Dash.section))
        TextButton({ browser.openWebPage("https://privacy.stammkneipe.dev/makarra/") }) {
            Text(stringResource(R.string.ai_policy))
        }
        ProminentButton({ model.consent(provider) }, enabled = !model.busy) { Text(stringResource(R.string.ai_accept)) }
    }
}

private fun UriHandler.openWebPage(url: String) {
    if (!url.startsWith("https://")) return
    try {
        openUri(url)
    } catch (ignored: IllegalArgumentException) {
        // A FOSS device can have no browser installed. Leave the chat navigable.
    }
}

@Composable
private fun Chat(
    model: CoachUi,
    finish: () -> Unit,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    // Follow the bottom while the reply grows, unless the user scrolled up to read.
    var follow by remember { mutableStateOf(true) }
    // Only the user scrolls up; following scrolls down. Reaching the bottom follows again.
    LaunchedEffect(scroll) {
        var previous = scroll.value
        snapshotFlow { scroll.value to scroll.maxValue }.collect { (value, max) ->
            if (value < previous) follow = false
            if (value >= max - FOLLOW_SLACK) follow = true
            previous = value
        }
    }
    LaunchedEffect(scroll.maxValue) { if (follow) scroll.scrollTo(scroll.maxValue) }
    LaunchedEffect(model.chat.last?.id) {
        follow = true
        scroll.scrollTo(scroll.maxValue)
    }
    val view = LocalView.current
    LaunchedEffect(model.finished) {
        model.finished?.let {
            view.announceForAccessibility(it)
            model.announced()
        }
    }
    val chat = model.chat
    Column {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                chat.turns.forEach { turn ->
                    Exchange(turn, model, turn.id == chat.last?.id, finish)
                }
                if (model.busy && chat.turns.isEmpty()) CircularProgressIndicator()
            }
            if (!follow) {
                SmallFloatingActionButton(
                    {
                        follow = true
                        scope.launch { scroll.animateScrollTo(scroll.maxValue) }
                    },
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    containerColor = dashColors().kraftFill,
                    contentColor = Color.White,
                ) { Icon(painterResource(R.drawable.ic_move_down), stringResource(R.string.ai_latest)) }
            }
        }
        if (chat.turns.isEmpty() && model.draft.isEmpty() && !model.busy) PlanActions(model)
        Composer(model)
    }
}

@Composable
private fun ColumnScope.Exchange(
    turn: CoachTurn,
    model: CoachUi,
    last: Boolean,
    finish: () -> Unit,
) {
    if (turn.message.isNotEmpty()) UserBubble(turn.message)
    if (turn.reply is CoachReply.Failed) {
        if (last) ErrorNote(turn.reply.reason, !model.busy, model::retry)
        return
    }
    CoachSignature()
    when (val reply = turn.reply) {
        is CoachReply.Waiting -> TypingDots(reply.step)
        is CoachReply.Streaming -> CoachBubble { Text(coachMarkdown(reply.text)) }
        is CoachReply.Answered -> {
            val text = reply.text.ifEmpty { stringResource(R.string.ai_card_prompt) }
            CoachBubble { Text(coachMarkdown(text)) }
            reply.card?.let { Confirmation(it, model, finish) }
        }
        is CoachReply.Resolved -> {
            CoachBubble { Text(coachMarkdown(reply.text.ifEmpty { stringResource(R.string.ai_card_prompt) })) }
            Receipt(reply.summary, reply.decision)
        }
        is CoachReply.Failed -> Unit
    }
}

@Composable
private fun PlanActions(model: CoachUi) {
    val suggest = stringResource(R.string.ai_suggest)
    val edit = stringResource(R.string.programs_edit_run)
    val next = stringResource(R.string.ai_next_workout)
    val colors = ButtonDefaults.textButtonColors(contentColor = dashColors().kraftFill)
    FlowRow {
        TextButton({ model.draft = "$suggest " }, colors = colors) {
            Text(stringResource(R.string.planning_plan_title))
        }
        TextButton({ model.draft = "$edit: " }, colors = colors) { Text(edit) }
    }
    TextButton({ model.draft = next }, colors = colors) { Text(next) }
}

/** Stays usable while a card is pending; only a streaming reply blocks sending. */
@Composable
private fun Composer(model: CoachUi) {
    val prompt = if (model.chat.pending == null) R.string.ai_prompt else R.string.ai_followup
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            model.draft,
            { if (it.length <= MESSAGE_LIMIT) model.draft = it },
            Modifier.weight(1f),
            label = { Text(stringResource(prompt)) },
            maxLines = 4,
        )
        Button(
            model::send,
            Modifier.padding(start = 8.dp),
            enabled = model.canSend,
            colors = ButtonDefaults.buttonColors(containerColor = dashColors().kraftFill, contentColor = Color.White),
        ) { Text(stringResource(R.string.ai_send)) }
    }
}
