package dev.stammkneipe.makarra.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.network.AiCard
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.dashColors

@Composable
internal fun Confirmation(
    card: AiCard,
    model: CoachUi,
    finish: () -> Unit,
) {
    val known = if (card.kind == "start" && card.destructive) R.string.ai_switch else labels[card.kind]
    val label = card.title ?: stringResource(known ?: R.string.ai_confirm)
    val enabled = !model.busy && model.chat.canDecide(card)
    JournalPanel {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val accent = if (card.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            val icon = if (card.destructive) R.drawable.ic_info else R.drawable.ic_tab_plan
            Icon(painterResource(icon), null, tint = accent)
            Text(
                stringResource(R.string.ai_proposal),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                color = accent,
            )
        }
        ProposalSummary(card.summary)
        val fill = if (card.destructive) MaterialTheme.colorScheme.error else dashColors().kraftFill
        Column {
            Button(
                onClick = { model.decide(card, true, finish) },
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget),
                enabled = enabled,
                shape = MaterialTheme.shapes.medium,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = fill,
                        contentColor = if (card.destructive) MaterialTheme.colorScheme.onError else Color.White,
                    ),
            ) {
                CoachButtonText(label)
            }
            TextButton(
                { model.decide(card, false, finish) },
                Modifier.fillMaxWidth(),
                enabled = enabled,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text(stringResource(R.string.ai_dismiss)) }
        }
    }
}

@Composable
private fun ProposalSummary(summary: String) {
    val sections = summary.split("\n\n")
    sections.forEachIndexed { index, section ->
        val title = index == 0 && sections.size > 1
        val style = if (title) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge
        Text(section, style = style.copy(textDirection = TextDirection.Content))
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
