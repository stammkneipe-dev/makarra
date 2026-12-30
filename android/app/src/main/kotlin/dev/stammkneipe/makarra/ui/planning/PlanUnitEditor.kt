package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.ProminentButton

/**
 * "Bearbeiten" before a unit starts: the exercise list, order, sets, reps or seconds, rest, and weights,
 * then the scope the save applies to. A unit that already started is not editable.
 */
@Composable
fun PlanUnitEditorScreen(
    unit: UnitDraft,
    failure: ApiFailure?,
    actions: UnitEditorActions,
) {
    val canSave = unit.dirty && unit.draft.exercises.isNotEmpty() && !unit.sending && unit.shown == null
    Scaffold(
        topBar = { UnitTopBar(canSave, unit.scope, actions) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = Dash.edge, vertical = Dash.row),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            item {
                JournalPanel {
                    PlanMasthead {
                        PlanHeading(unit.plan.title)
                        PlanCaption(dayTitle(unit.plan.plannedOn, currentLocale()))
                    }
                }
            }
            failure?.let { item { FailureText(it) } }
            item { DashSectionTitle(stringResource(R.string.planning_plan_exercises)) }
            itemsIndexed(
                unit.draft.exercises,
                key = { index, exercise -> "$index-${exercise.exerciseId}" },
            ) { index, exercise ->
                PlanExerciseEditRow(index, exercise, unit.draft.exercises.size, actions.edit)
            }
            item {
                OutlinedButton(
                    onClick = actions.addExercise,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                ) { Text(stringResource(R.string.planning_add_exercise)) }
            }
            item { ScopeCard(unit, actions.chooseScope) }
            unit.shown?.let { shown ->
                item {
                    DashCard {
                        Text(stringResource(R.string.plan_preview_title), style = MaterialTheme.typography.titleMedium)
                        SeriesPreviewRows(shown.preview)
                        ProminentButton(
                            onClick = actions.applyPreview,
                            enabled = !shown.preview.blocked && !unit.sending,
                            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                        ) { Text(stringResource(R.string.plan_apply)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnitTopBar(
    canSave: Boolean,
    scope: EditScope,
    actions: UnitEditorActions,
) {
    PlanEditorBar(
        title = stringResource(R.string.plan_edit_title),
        navigation = {
            IconButton(onClick = actions.back) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.programs_cancel))
            }
        },
    ) {
        PlanSave(
            canSave,
            actions.save,
            stringResource(if (scope == EditScope.Unit) R.string.planning_save else R.string.plan_preview_button),
        )
    }
}

@Composable
private fun ScopeCard(
    unit: UnitDraft,
    onChoose: (EditScope) -> Unit,
) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        DashSectionTitle(stringResource(R.string.plan_edit_scope))
        DashCard {
            unit.scopes.forEach { scope ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = Dash.touchTarget)
                        .selectable(selected = scope == unit.scope, role = Role.RadioButton) { onChoose(scope) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = scope == unit.scope, onClick = null)
                    Column(Modifier.padding(start = Dash.row)) {
                        val title =
                            if (scope == EditScope.ProgramPosition) {
                                stringResource(R.string.plan_edit_scope_program, unit.plan.title)
                            } else {
                                stringResource(scope.label())
                            }
                        Text(title, Modifier.semantics { heading() })
                        Text(
                            stringResource(scope.hint()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun EditScope.label(): Int =
    when (this) {
        EditScope.Unit -> R.string.plan_edit_scope_unit
        EditScope.Week -> R.string.plan_edit_scope_week
        EditScope.Routine -> R.string.plan_edit_scope_routine
        EditScope.ProgramPosition -> R.string.plan_edit_scope_program
    }

private fun EditScope.hint(): Int =
    when (this) {
        EditScope.Unit -> R.string.plan_edit_hint_unit
        EditScope.Week -> R.string.plan_edit_hint_week
        EditScope.Routine -> R.string.plan_edit_hint_routine
        EditScope.ProgramPosition -> R.string.plan_edit_hint_program
    }
