package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.ui.planning.Call
import kotlinx.coroutines.launch

private const val MAX_NAME_LENGTH = 80

@Composable
internal fun GymNameDialog(
    initial: String?,
    save: suspend (String) -> Call<Gym>,
    onDismiss: () -> Unit,
    onSaved: (Gym) -> Unit,
) {
    var name by rememberSaveable(initial) { mutableStateOf(initial.orEmpty()) }
    val trimmed = name.trim()
    val tooLong = trimmed.length > MAX_NAME_LENGTH
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<ApiFailure?>(null) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(if (initial == null) R.string.gym_new else R.string.gym_rename)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        failure = null
                    },
                    enabled = !saving,
                    isError = tooLong || failure is ApiFailure.Conflict,
                    label = { Text(stringResource(R.string.gym_name)) },
                    placeholder = { Text(stringResource(R.string.gym_name_hint)) },
                    singleLine = true,
                )
                if (tooLong) {
                    val message = stringResource(R.string.gym_name_limit, MAX_NAME_LENGTH)
                    Text(message, color = MaterialTheme.colorScheme.error)
                }
                failure?.let {
                    if (it is ApiFailure.Conflict) {
                        Text(stringResource(R.string.gym_name_taken), color = MaterialTheme.colorScheme.error)
                    } else {
                        StudioError(it)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && !tooLong && trimmed.isNotEmpty() && trimmed != initial,
                onClick = {
                    saving = true
                    scope.launch {
                        when (val result = save(trimmed)) {
                            is Call.Ok -> onSaved(result.value)
                            is Call.Err -> failure = result.failure
                        }
                        saving = false
                    }
                },
            ) { Text(stringResource(if (saving) R.string.gym_saving else R.string.settings_save)) }
        },
        dismissButton = { CancelGymDialog(!saving, onDismiss) },
    )
}

@Composable
internal fun DeleteGymDialog(
    name: String,
    delete: suspend () -> Call<Unit>,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<ApiFailure?>(null) }
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = { Text(stringResource(R.string.gym_delete_title, name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.gym_delete_body))
                failure?.let { StudioError(it) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !deleting,
                onClick = {
                    deleting = true
                    scope.launch {
                        when (val result = delete()) {
                            is Call.Ok -> onDeleted()
                            is Call.Err -> failure = result.failure
                        }
                        deleting = false
                    }
                },
            ) { Text(stringResource(R.string.gym_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { CancelGymDialog(!deleting, onDismiss) },
    )
}

@Composable
private fun CancelGymDialog(
    enabled: Boolean,
    onDismiss: () -> Unit,
) {
    TextButton(onClick = onDismiss, enabled = enabled) { Text(stringResource(R.string.training_cancel)) }
}
