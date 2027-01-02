package dev.stammkneipe.makarra.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.network.AiAnswers
import dev.stammkneipe.makarra.network.AiProvider
import dev.stammkneipe.makarra.network.CoachApi
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalHeader
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalPanelHeading
import dev.stammkneipe.makarra.ui.LocalProfileAccess
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.onboarding.ProgramAnswers
import dev.stammkneipe.makarra.ui.onboarding.label

internal val LocalAiApi = staticCompositionLocalOf<CoachApi?> { null }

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
        ProminentButton(
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget),
        ) {
            CoachButtonText(stringResource(R.string.ai_plan_with))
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
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.imePadding().navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            JournalHeader(stringResource(R.string.ai_title)) {
                AiMenu(model)
                if (close == null) {
                    LocalProfileAccess.current?.invoke()
                } else {
                    IconButton(onClick = close) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.ai_close))
                    }
                }
            }
            Column(Modifier.widthIn(max = 680.dp).fillMaxSize().padding(horizontal = Dash.edge)) {
                when (val phase = model.phase) {
                    AiPhase.Loading -> CoachLoading()
                    AiPhase.Offline -> Offline(model)
                    is AiPhase.Consent -> Consent(model, phase.provider)
                    AiPhase.Chat -> Chat(model, finish)
                }
            }
        }
    }
}

@Composable
private fun AiMenu(model: CoachUi) {
    var show by remember { mutableStateOf(false) }
    Box {
        IconButton({ show = true }, enabled = !model.busy) {
            Icon(painterResource(R.drawable.ic_more), stringResource(R.string.ai_chat_options))
        }
        DropdownMenu(
            expanded = show,
            onDismissRequest = { show = false },
            shape = Dash.controlRadius,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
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
}

@Composable
internal fun CoachLoading() {
    Row(
        Modifier.fillMaxSize().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Dash.gap, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(Dash.section), strokeWidth = 2.dp)
        Text(stringResource(R.string.skeleton_loading), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Offline(model: CoachUi) {
    val browser = LocalUriHandler.current
    CoachPage {
        JournalPanel {
            JournalPanelHeading(stringResource(R.string.ai_offline))
            ProminentButton(
                model::load,
                Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget),
                enabled = !model.busy,
            ) { CoachButtonText(stringResource(R.string.ai_retry)) }
        }
        CoachAction(stringResource(R.string.ai_mcp), R.drawable.ic_link) {
            browser.openWebPage("https://makarra.stammkneipe.dev/mcp-setup")
        }
    }
}

@Composable
private fun Consent(
    model: CoachUi,
    provider: AiProvider,
) {
    val browser = LocalUriHandler.current
    CoachPage {
        JournalPanel {
            JournalPanelHeading(stringResource(R.string.ai_policy))
            Text(stringResource(R.string.ai_disclosure), style = MaterialTheme.typography.bodyLarge)
            if (provider.zdr) {
                Text(
                    stringResource(R.string.ai_zdr),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            PolicyLink("${provider.name} · ${provider.region}") { browser.openWebPage(provider.privacy) }
            PolicyLink(stringResource(R.string.app_name)) {
                browser.openWebPage("https://privacy.stammkneipe.dev/makarra/")
            }
        }
        ProminentButton(
            { model.consent(provider) },
            Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget),
            enabled = !model.busy,
        ) { CoachButtonText(stringResource(R.string.ai_accept)) }
    }
}

@Composable
private fun PolicyLink(
    name: String,
    open: () -> Unit,
) {
    val policy = stringResource(R.string.ai_policy)
    TextButton(onClick = open) {
        Icon(painterResource(R.drawable.ic_link), policy, Modifier.size(Dash.edge))
        Text(name, Modifier.padding(start = Dash.row))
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
