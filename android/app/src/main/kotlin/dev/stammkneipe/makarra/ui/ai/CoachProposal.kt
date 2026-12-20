package dev.stammkneipe.makarra.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.network.AiCard
import dev.stammkneipe.makarra.ui.dashColors

@Composable
internal fun ColumnScope.Confirmation(
    card: AiCard,
    model: AiModel,
    finish: () -> Unit,
) {
    val known = if (card.kind == "start" && card.destructive) R.string.ai_switch else labels[card.kind]
    val label = card.title ?: stringResource(known ?: R.string.ai_confirm)
    val enabled = !model.busy && model.chat.canDecide(card)
    val accent = if (card.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    // Every surface token is one colour in MakarraTheme; border and elevation lift the card off the page.
    Card(
        Modifier.align(Alignment.Start).widthIn(max = BUBBLE_WIDTH),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = BorderStroke(1.dp, dashColors().hairline),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val icon = if (card.destructive) R.drawable.ic_info else R.drawable.ic_workout
                Icon(painterResource(icon), null, Modifier.size(18.dp), tint = accent)
                Text(
                    stringResource(R.string.ai_proposal),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
            }
            card.summary.split("\n\n").forEach { section ->
                Text(section, style = MaterialTheme.typography.bodyLarge)
            }
            HorizontalDivider(color = dashColors().hairline)
            val fill = if (card.destructive) MaterialTheme.colorScheme.error else dashColors().kraftFill
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { model.decide(card, true, finish) },
                    enabled = enabled,
                    colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = Color.White),
                ) { Text(label, fontWeight = FontWeight.SemiBold) }
                TextButton(
                    { model.decide(card, false, finish) },
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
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
