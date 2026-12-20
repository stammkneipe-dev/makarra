package dev.stammkneipe.makarra.ui.training

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DefaultWatchFlow
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.SetPath
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.Stepper

internal enum class SetValue { Reps, Weight }

internal data class SetSelection(
    val exercise: LocalId,
    val set: LocalId,
    val field: SetValue,
)

/** One selection for the entire list, by stable IDs so reordering never redirects an edit. */
internal class SetEditor {
    var current by mutableStateOf<SetSelection?>(null)
        private set

    fun select(next: SetSelection) {
        current = next.takeUnless { it == current }
    }

    fun close() {
        current = null
    }
}

@Composable
internal fun SetAdjustmentBar(
    editor: SetEditor,
    draft: WorkoutDraft,
    actions: LiveActions,
    normalBar: @Composable () -> Unit,
) {
    val selected = editor.current
    val exercise = draft.exercises.find { it.id == selected?.exercise }
    val set = exercise?.sets?.find { it.id == selected?.set && !it.done }
    if (selected == null || exercise == null || set == null) {
        if (selected != null) LaunchedEffect(selected) { editor.close() }
        normalBar()
        return
    }
    BackHandler(onBack = editor::close)
    val path = SetPath(draft.exercises.indexOf(exercise), exercise.sets.indexOf(set))
    val label = DefaultWatchFlow.label(path, draft.exercises) ?: setLabel(exercise, set)
    val caption = "${exercise.name} · $label"
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = EDGE, vertical = GAP)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    caption,
                    Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                )
                (draft.rest as? RestState.Running)?.let { RestTile(it, actions::skipRest, Modifier.weight(1f)) }
                IconButton(onClick = editor::close) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.training_rest_done))
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = Dash.unit),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AdjustValue(selected, set, actions)
                ProminentButton(onClick = { actions.toggle(exercise.id, set.id) }) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        stringResource(R.string.training_complete_label, caption),
                    )
                }
            }
        }
    }
}

@Composable
private fun AdjustValue(
    selected: SetSelection,
    set: DraftSet,
    actions: LiveActions,
) {
    when (selected.field) {
        SetValue.Reps ->
            Stepper(
                stringResource(R.string.training_reps_value, set.reps),
                stringResource(R.string.training_reps_minus) to stringResource(R.string.training_reps_plus),
            ) { actions.edit(selected.exercise, set.id, set.reps + it, set.weightKg) }
        SetValue.Weight ->
            Stepper(
                weightText(set.weightKg),
                stringResource(R.string.training_weight_minus) to stringResource(R.string.training_weight_plus),
            ) {
                val kg = if (it > 0) heavier(set.weightKg) else lighter(set.weightKg)
                actions.edit(selected.exercise, set.id, set.reps, kg)
            }
    }
}
