package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import dev.stammkneipe.makarra.ui.Dash

/**
 * The ⋮ menu of a live exercise: "Mit nächster Übung verbinden", "Supersatz auflösen", "Aufwärmen
 * vorschlagen", like iOS `ExerciseMenu.swift`. A refused link shows the domain's message on the screen.
 */
@Composable
internal fun ExerciseMenu(
    exerciseName: String,
    choices: MenuChoices,
    actions: MenuActions,
) {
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
            if (choices.canSwap) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.training_menu_swap)) },
                    onClick = { pick(actions.swap) },
                )
            }
            if (choices.canSuggestWarmups) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.training_menu_suggest_warmups)) },
                    onClick = { pick(actions.suggestWarmups) },
                )
            }
        }
    }
}
