package dev.stammkneipe.makarra.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import dev.stammkneipe.makarra.model.WatchSnapshot

/** The Apple Watch toolbar's `FinishButton(iconOnly)`: off until a work set is done. */
@Composable
internal fun FinishFlag(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(R.drawable.ic_finish_flag), contentDescription = stringResource(R.string.wear_finish))
    }
}

/**
 * iOS `DoneView`: every set counted off. A phone that takes a finish from the watch gets the
 * button (and the failed text after a failed save); an older phone keeps "finish on the phone".
 */
@Composable
internal fun DoneContent(
    played: WatchSnapshot,
    finish: FinishUi,
    onFinish: () -> Unit,
) {
    val remaining = played.setsTotal - played.setsDone
    if (!finish.supported) {
        Text(stringResource(R.string.wear_done_finish_on_phone), textAlign = TextAlign.Center)
        return
    }
    if (remaining <= 0) Text(stringResource(R.string.wear_all_done), textAlign = TextAlign.Center)
    Button(onClick = onFinish, enabled = finish.canFinish, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.wear_finish), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
}

/** iOS `SavingView`: the finish is on its way; the phone answers with the saved ending. */
@Composable
internal fun SavingContent() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator()
        Text(stringResource(R.string.wear_saving), textAlign = TextAlign.Center)
    }
}

/** iOS `FinishFailedBanner`: the phone's POST failed; the finish can be tried again. */
@Composable
internal fun FinishFailedBanner() {
    Text(
        stringResource(R.string.wear_save_failed),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.labelSmall,
        textAlign = TextAlign.Center,
    )
}

/** "Training beenden?" with "Weiter" and "Beenden", as on the Apple Watch. */
@Composable
internal fun FinishDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wear_finish_confirm_title), textAlign = TextAlign.Center) },
        confirmButton = {
            val end = stringResource(R.string.wear_finish_end)
            AlertDialogDefaults.ConfirmButton(
                onClick = onConfirm,
                modifier = Modifier.semantics { contentDescription = end },
            )
        },
        dismissButton = {
            val keepGoing = stringResource(R.string.wear_finish_continue)
            AlertDialogDefaults.DismissButton(
                onClick = onDismiss,
                modifier = Modifier.semantics { contentDescription = keepGoing },
            )
        },
    )
}
