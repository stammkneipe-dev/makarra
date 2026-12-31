package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalBar
import dev.stammkneipe.makarra.ui.ProminentButton

@Composable
internal fun FormScaffold(
    title: Int,
    status: FormStatus,
    onSave: () -> Unit,
    onBack: () -> Unit,
    fields: @Composable () -> Unit,
) {
    val focus = LocalFocusManager.current
    Scaffold(
        topBar = { JournalBar(stringResource(title), onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = Dash.edge),
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = Dash.gap),
                verticalArrangement = Arrangement.spacedBy(Dash.pad),
            ) {
                fields()
                FormFeedback(status)
            }
            ProminentButton(
                onClick = {
                    focus.clearFocus()
                    onSave()
                },
                enabled = status != FormStatus.Saving,
                modifier = Modifier.fillMaxWidth().padding(bottom = Dash.gap).heightIn(min = Dash.largeTarget),
            ) { Text(stringResource(R.string.tracking_save), style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun FormFeedback(status: FormStatus) {
    if (status == FormStatus.Editing) return
    val feedback = remember { BringIntoViewRequester() }
    Box(Modifier.bringIntoViewRequester(feedback)) {
        if (status == FormStatus.Saving) {
            TrackingLoading()
        } else {
            StatusText(status)
        }
    }
    LaunchedEffect(status) { feedback.bringIntoView() }
}

@Composable
internal fun NumberField(
    value: String,
    label: Int,
    keyboard: KeyboardType,
    limit: Int = NUMBER_MAX,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(limit)) },
        label = { Text(stringResource(label), style = MaterialTheme.typography.bodyMedium) },
        singleLine = true,
        shape = Dash.controlRadius,
        textStyle =
            MaterialTheme.typography.titleLarge.copy(
                fontFeatureSettings = "tnum",
                textDirection = TextDirection.Ltr,
            ),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun NotesField(
    value: String,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(SessionLimits.NOTES_MAX)) },
        label = { Text(stringResource(R.string.tracking_field_notes)) },
        shape = Dash.controlRadius,
        minLines = 2,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Longer than any valid number of the forms; keeps a pasted text from growing the field. */
private const val NUMBER_MAX = 12
