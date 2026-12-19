package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.ui.Dash

/**
 * The ⋮ menu of a live exercise: the iOS `ExerciseMenu.swift` actions. A cardio exercise only moves;
 * strength exercises offer warm-up suggestion, add work/warm-up set, change rest, swap, remember
 * machine settings, superset linking, and the exercise order moves.
 */
@Suppress("LongMethod") // One menu entry per iOS ExerciseMenu action.
@Composable
internal fun ExerciseMenu(
    exerciseName: String,
    choices: MenuChoices,
    actions: MenuActions,
) {
    if (choices.isCardio && choices.moves.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val description = stringResource(R.string.training_menu_label, exerciseName)
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(Dash.largeTarget)) {
            Icon(painterResource(R.drawable.ic_more), contentDescription = description)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val pick = { action: () -> Unit ->
                open = false
                action()
            }
            if (!choices.isCardio) {
                if (choices.offersWarmupRamp) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.training_menu_suggest_warmups)) },
                        enabled = choices.canSuggestWarmups,
                        onClick = { pick(actions.suggestWarmups) },
                    )
                    if (!choices.canSuggestWarmups) {
                        Text(
                            stringResource(R.string.training_warmup_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Dash.pad, vertical = Dash.unit),
                        )
                    }
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.training_menu_add_set)) },
                    enabled = choices.canAddWorkSet,
                    onClick = { pick(actions.addWorkSet) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.training_menu_add_warmup)) },
                    enabled = choices.canAddWarmupSet,
                    onClick = { pick(actions.addWarmupSet) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.training_menu_change_rest)) },
                    enabled = choices.canChangeRest,
                    onClick = { pick(actions.changeRest) },
                )
                if (choices.canSwap) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.training_menu_swap)) },
                        onClick = { pick(actions.swap) },
                    )
                }
                if (choices.canRememberSettings) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.training_menu_remember_settings)) },
                        onClick = { pick(actions.rememberSettings) },
                    )
                }
                if (choices.canLinkNext) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.training_menu_link_next)) },
                        onClick = { pick(actions.linkNext) },
                    )
                }
                if (choices.inSuperset) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.training_menu_unlink)) },
                        onClick = { pick(actions.unlink) },
                    )
                }
            }
            choices.moves.forEach { move ->
                DropdownMenuItem(
                    text = { Text(stringResource(move.title())) },
                    onClick = {
                        open = false
                        actions.move(move)
                    },
                )
            }
        }
    }
}

internal fun ExerciseMove.title(): Int =
    when (this) {
        ExerciseMove.Top -> R.string.training_menu_move_top
        ExerciseMove.Up -> R.string.training_menu_move_up
        ExerciseMove.Down -> R.string.training_menu_move_down
    }

internal fun ExerciseMove.icon(): Int =
    when (this) {
        ExerciseMove.Top -> R.drawable.ic_move_top
        ExerciseMove.Up -> R.drawable.ic_move_up
        ExerciseMove.Down -> R.drawable.ic_move_down
    }
