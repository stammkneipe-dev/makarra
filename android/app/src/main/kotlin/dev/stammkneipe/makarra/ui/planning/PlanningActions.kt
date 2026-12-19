package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton

/**
 * "Training planen" and "Ohne Plan starten", stacked and full width like iOS `PlanningActions`. [todayFirst]
 * swaps which one is prominent: with no plan for today, starting now is the way in.
 */
@Composable
fun PlanningActions(
    plan: () -> Unit,
    startFree: () -> Unit,
    todayFirst: Boolean,
) {
    val planButton = @Composable { prominent: Boolean ->
        ActionButton(prominent, stringResource(R.string.planning_plan_title), plan)
    }
    val free = @Composable { prominent: Boolean ->
        ActionButton(prominent, stringResource(R.string.kraft_start_free), startFree)
    }
    Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        if (todayFirst) {
            free(true)
            planButton(false)
        } else {
            planButton(true)
            free(false)
        }
    }
}

@Composable
private fun ActionButton(
    prominent: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    val modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget)
    if (prominent) {
        ProminentButton(onClick = onClick, modifier = modifier) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick, shape = MaterialTheme.shapes.medium, modifier = modifier) { Text(label) }
    }
}
