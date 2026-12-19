package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
        IconButton(onClick = { open = true }, modifier = Modifier.size(Dash.touchTarget)) {
            Icon(painterResource(R.drawable.ic_more), contentDescription = description)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.large) {
            val pick = { action: () -> Unit ->
                open = false
                action()
            }
            if (!choices.isCardio) {
                SetMenuItems(choices, actions, pick)
                MenuItem(R.string.training_menu_change_rest, R.drawable.ic_timer, choices.canChangeRest) {
                    pick(actions.changeRest)
                }
                if (choices.canSwap) {
                    MenuItem(R.string.training_menu_swap, R.drawable.ic_swap_vert) { pick(actions.swap) }
                }
                if (choices.canRememberSettings) {
                    MenuItem(R.string.training_menu_remember_settings, R.drawable.ic_save) {
                        pick(actions.rememberSettings)
                    }
                }
                if (choices.canLinkNext || choices.inSuperset) {
                    HorizontalDivider()
                    if (choices.inSuperset) {
                        MenuItem(R.string.training_menu_unlink, R.drawable.ic_link_off) { pick(actions.unlink) }
                    } else {
                        MenuItem(R.string.training_menu_link_next, R.drawable.ic_link) { pick(actions.linkNext) }
                    }
                }
                if (choices.moves.isNotEmpty()) HorizontalDivider()
            }
            choices.moves.forEach { move ->
                MenuItem(move.title(), move.icon()) { pick { actions.move(move) } }
            }
        }
    }
}

@Composable
private fun SetMenuItems(
    choices: MenuChoices,
    actions: MenuActions,
    pick: (() -> Unit) -> Unit,
) {
    if (choices.offersWarmupRamp) {
        MenuItem(R.string.training_menu_suggest_warmups, R.drawable.ic_warmup, choices.canSuggestWarmups) {
            pick(actions.suggestWarmups)
        }
        if (!choices.canSuggestWarmups) {
            Text(
                stringResource(R.string.training_warmup_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Dash.pad, vertical = Dash.unit),
            )
        }
        HorizontalDivider()
    }
    MenuItem(R.string.training_menu_add_set, R.drawable.ic_add_set, choices.canAddWorkSet) { pick(actions.addWorkSet) }
    MenuItem(R.string.training_menu_add_warmup, R.drawable.ic_add, choices.canAddWarmupSet) {
        pick(actions.addWarmupSet)
    }
}

@Composable
private fun MenuItem(
    title: Int,
    icon: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(title)) },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        enabled = enabled,
        onClick = onClick,
    )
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
