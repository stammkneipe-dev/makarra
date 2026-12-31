package dev.stammkneipe.makarra.ui.ai

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors

private const val MESSAGE_LIMIT = 1000
private const val LARGE_FONT = 1.4f

@Composable
internal fun CoachPage(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(vertical = Dash.pad),
        verticalArrangement = Arrangement.spacedBy(Dash.gap),
        content = content,
    )
}

@Composable
internal fun CoachButtonText(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
    )
}

@Composable
internal fun CoachHeadline(title: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
        )
        if (LocalDensity.current.fontScale < LARGE_FONT) {
            Image(painterResource(R.drawable.share_plate_mark), null, Modifier.size(Dash.largeTarget))
        }
    }
}

@Composable
internal fun CoachAction(
    title: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
) {
    DashCard(onClick = onClick) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dash.gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ConversationStarters(model: CoachUi) {
    val suggest = stringResource(R.string.ai_suggest)
    val edit = stringResource(R.string.programs_edit_run)
    val next = stringResource(R.string.ai_next_workout)
    val showActions = model.draft.isEmpty()
    CoachPage {
        JournalPanel {
            CoachHeadline(stringResource(R.string.ai_welcome))
            if (showActions) {
                ProminentButton(
                    { model.draft = "$suggest " },
                    Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget),
                ) { CoachButtonText(stringResource(R.string.planning_plan_title)) }
            }
        }
        if (showActions) {
            CoachAction(edit, R.drawable.ic_gym_edit) { model.draft = "$edit: " }
            CoachAction(next, R.drawable.ic_tab_plan) { model.draft = next }
        }
    }
}

/** A pending proposal still allows follow-ups. Only the model determines when a draft can be sent. */
@Composable
internal fun Composer(model: CoachUi) {
    val prompt = stringResource(if (model.chat.pending == null) R.string.ai_prompt else R.string.ai_followup)
    val surface = MaterialTheme.colorScheme.surface
    OutlinedTextField(
        value = model.draft,
        onValueChange = { if (it.length <= MESSAGE_LIMIT) model.draft = it },
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = Dash.gap)
                .semantics { if (model.draft.isNotEmpty()) contentDescription = prompt },
        placeholder = { Text(prompt) },
        maxLines = 4,
        shape = Dash.cardRadius,
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = surface,
                unfocusedContainerColor = surface,
            ),
        trailingIcon = {
            FilledIconButton(
                onClick = model::send,
                modifier = Modifier.padding(Dash.row).size(Dash.touchTarget),
                enabled = model.canSend,
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = dashColors().kraftFill,
                        contentColor = Color.White,
                    ),
            ) {
                Icon(painterResource(R.drawable.ic_move_up), stringResource(R.string.ai_send))
            }
        },
    )
}
