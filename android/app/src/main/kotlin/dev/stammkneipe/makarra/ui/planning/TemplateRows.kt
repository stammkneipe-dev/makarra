package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.SwipeAction
import dev.stammkneipe.makarra.ui.SwipeRow

/** iOS `RoutineViews`: swipe from the end, confirm, delete. A routine says that planned workouts stay. */
@Composable
internal fun TemplateRow(
    template: Template,
    actions: PlanListActions,
) {
    var confirming by rememberSaveable(template.id) { mutableStateOf(false) }
    val label = stringResource(R.string.planning_template_delete_label, template.title)
    SwipeRow(end = SwipeAction(label, { confirming = true }, destructive = true)) { TemplateItem(template, actions) }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.planning_template_delete_title)) },
            text = {
                val text =
                    if (template.weekdays.isEmpty()) {
                        R.string.planning_template_delete_plain
                    } else {
                        R.string.planning_template_delete_routine
                    }
                Text(stringResource(text, template.title))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    actions.deleteTemplate(template)
                }) { Text(stringResource(R.string.planning_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.programs_cancel)) }
            },
        )
    }
}

@Composable
private fun TemplateItem(
    template: Template,
    actions: PlanListActions,
) {
    val locale = currentLocale()
    val days = template.weekdays.filter(Weekdays::isValid).joinToString(", ") { weekdayShort(it, locale) }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
        headlineContent = { Text(template.title, style = MaterialTheme.typography.titleMedium) },
        supportingContent = {
            Text(if (days.isEmpty()) stringResource(R.string.planning_template_no_days) else days)
        },
        trailingContent =
            if (template.weekdays.isEmpty()) {
                null
            } else {
                {
                    val label = stringResource(R.string.planning_routine_active, template.title)
                    Switch(
                        checked = !template.paused,
                        onCheckedChange = { active -> actions.pause(template, !active) },
                        modifier = Modifier.semantics { this.contentDescription = label },
                    )
                }
            },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = Dash.touchTarget)
                .clip(MaterialTheme.shapes.large)
                .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), MaterialTheme.shapes.large)
                .clickable(role = Role.Button) { actions.editTemplate(template) },
    )
}
