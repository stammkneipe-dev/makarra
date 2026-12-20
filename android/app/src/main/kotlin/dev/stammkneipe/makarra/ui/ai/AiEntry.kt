package dev.stammkneipe.makarra.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.network.AiAnswers
import dev.stammkneipe.makarra.network.AiCard
import dev.stammkneipe.makarra.network.AiProvider
import dev.stammkneipe.makarra.network.OkHttpMakarraApi
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.onboarding.ProgramAnswers
import dev.stammkneipe.makarra.ui.onboarding.label

internal val LocalAiApi = staticCompositionLocalOf<OkHttpMakarraApi?> { null }
private const val MESSAGE_LIMIT = 1000
private const val FOLLOW_SLACK = 48

@Composable
internal fun AiEntry(
    answers: ProgramAnswers? = null,
    preferences: String = "",
    finish: () -> Unit = {},
) {
    val api = LocalAiApi.current ?: return
    var open by remember { mutableStateOf(false) }
    if (answers == null) {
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
                        answers?.let {
                            AiAnswers(it.frequency.weeklyTarget, it.equipment.name, it.frequency.weeklyTarget)
                        }
                    AiModel(api, scope, suggestion, context)
                }
            LaunchedEffect(model) { model.load() }
            AiScreen(model, { open = false }, finish)
        }
    }
}

@Composable
internal fun AiScreen(
    model: AiModel,
    close: () -> Unit,
    finish: () -> Unit,
) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.imePadding().padding(Dash.edge)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ai_title),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                AiMenu(model)
                TextButton(close) { Text(stringResource(R.string.ai_close)) }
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
private fun AiMenu(model: AiModel) {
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
private fun Offline(model: AiModel) {
    val browser = LocalUriHandler.current
    Text(stringResource(R.string.ai_offline), Modifier.padding(vertical = Dash.section))
    ProminentButton({ browser.openWebPage("https://makarra.stammkneipe.dev/mcp-setup") }) {
        Text(stringResource(R.string.ai_mcp))
    }
    TextButton(model::load, enabled = !model.busy) { Text(stringResource(R.string.ai_retry)) }
}

@Composable
private fun Consent(
    model: AiModel,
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
    model: AiModel,
    finish: () -> Unit,
) {
    val scroll = rememberScrollState()
    // Follow the bottom while the reply grows, unless the user scrolled up to read.
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(scroll.isScrollInProgress) {
        if (scroll.isScrollInProgress) return@LaunchedEffect
        follow = scroll.value >= scroll.maxValue - FOLLOW_SLACK
    }
    LaunchedEffect(scroll.maxValue) { if (follow) scroll.scrollTo(scroll.maxValue) }
    val view = LocalView.current
    LaunchedEffect(model.finished) {
        model.finished?.let {
            view.announceForAccessibility(it)
            model.announced()
        }
    }
    Column {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            model.turns.forEach { turn ->
                UserBubble(turn.message)
                if (turn.reply.isNotEmpty()) CoachBubble { Text(coachMarkdown(turn.reply)) }
            }
            model.live?.let { live ->
                UserBubble(live.message)
                LiveBubble(live.reply, !model.busy, model::retry)
            }
            model.pending?.let { Confirmation(it, model, finish) }
            if (model.saved) Text(stringResource(R.string.ai_done))
            if (model.busy && model.live == null) CircularProgressIndicator()
        }
        if (model.pending == null && model.draft.isEmpty() && !model.busy) PlanActions(model)
        Composer(model)
    }
}

@Composable
private fun PlanActions(model: AiModel) {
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

@Composable
private fun Composer(model: AiModel) {
    val enabled = !model.busy && model.pending == null
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            model.draft,
            { if (it.length <= MESSAGE_LIMIT) model.draft = it },
            Modifier.weight(1f),
            enabled = model.pending == null,
            label = { Text(stringResource(R.string.ai_prompt)) },
            maxLines = 4,
        )
        Button(
            model::send,
            enabled = enabled && model.draft.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = dashColors().kraftFill, contentColor = Color.White),
        ) { Text(stringResource(R.string.ai_send)) }
    }
}

@Composable
private fun ColumnScope.Confirmation(
    card: AiCard,
    model: AiModel,
    finish: () -> Unit,
) {
    val known = if (card.kind == "start" && card.destructive) R.string.ai_switch else labels[card.kind]
    val label = card.title ?: stringResource(known ?: R.string.ai_confirm)
    // Every surface token is one colour in MakarraTheme; border and elevation lift the card off the page.
    Card(
        Modifier.align(Alignment.Start).widthIn(max = BUBBLE_WIDTH),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = BorderStroke(1.dp, dashColors().hairline),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            card.summary.split("\n\n").forEach { section ->
                Text(section, style = MaterialTheme.typography.bodyLarge)
            }
            val fill = if (card.destructive) MaterialTheme.colorScheme.error else dashColors().kraftFill
            Row(
                Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { model.decide(true, finish) },
                    enabled = !model.busy,
                    colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = Color.White),
                ) { Text(label) }
                TextButton(
                    { model.decide(false, finish) },
                    enabled = !model.busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = dashColors().kraft),
                ) { Text(stringResource(R.string.ai_dismiss)) }
            }
        }
    }
}

private val labels =
    mapOf(
        "start" to R.string.ai_start,
        "ready" to R.string.ai_ready,
        "schedule" to R.string.ai_ready,
        "edit" to R.string.programs_edit_run,
        "days" to R.string.ai_days,
        "targets" to R.string.ai_targets,
        "progression" to R.string.ai_progression,
        "note" to R.string.ai_note,
        "swap" to R.string.ai_swap,
        "end" to R.string.ai_end,
        "delete" to R.string.ai_delete,
    )
