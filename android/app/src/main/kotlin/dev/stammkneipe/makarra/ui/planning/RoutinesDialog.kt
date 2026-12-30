package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton

/** "Routinen (n) ›": each routine with its days, its editor, and the way to a new one. */
@Composable
fun RoutinesDialog(
    routines: List<Template>,
    onEdit: (Template) -> Unit,
    onNew: () -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { PlanHeading(stringResource(R.string.plan_routines_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dash.row),
            ) {
                routines.forEach { routine ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(routine.title, style = MaterialTheme.typography.titleMedium)
                            RoutineDays(routine)
                        }
                        TextButton(
                            onClick = { onEdit(routine) },
                            modifier = Modifier.heightIn(min = Dash.touchTarget),
                        ) { Text(stringResource(R.string.plan_routine_edit)) }
                    }
                }
                ProminentButton(onClick = onNew, modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget)) {
                    Text(stringResource(R.string.plan_routine_new))
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.plan_close)) } },
    )
}
