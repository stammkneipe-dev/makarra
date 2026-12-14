package dev.stammkneipe.makarra.ui.login

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.auth.LoginError
import dev.stammkneipe.makarra.ui.ProminentButton

private val EDGE = 20.dp
private val GAP = 12.dp
private val TOUCH_TARGET = 48.dp

/**
 * The login (#153 step 2): the stammkneipe account in a Custom Tab first, the API-token paste collapsed below.
 * Stateless apart from the field text; [busy] disables both while a sign-in is checked.
 */
@Composable
fun LoginScreen(
    error: LoginError?,
    busy: Boolean,
    onBrowser: () -> Unit,
    onPaste: (String) -> Unit,
) {
    var showsToken by rememberSaveable { mutableStateOf(false) }
    var token by rememberSaveable { mutableStateOf("") }
    val submit = { if (!busy) onPaste(token) }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(EDGE),
            verticalArrangement = Arrangement.spacedBy(GAP),
        ) {
            Text(stringResource(R.string.login_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.login_intro), style = MaterialTheme.typography.bodyLarge)
            ProminentButton(
                onClick = onBrowser,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_TARGET),
            ) { Text(stringResource(R.string.login_browser)) }
            Text(
                stringResource(R.string.login_providers),
                Modifier.align(Alignment.CenterHorizontally),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(
                onClick = { showsToken = !showsToken },
                modifier = Modifier.heightIn(min = TOUCH_TARGET),
            ) { Text(stringResource(R.string.login_token_section)) }
            AnimatedVisibility(showsToken) {
                TokenPaste(token, busy, onChange = { token = it }, onSubmit = submit)
            }
            if (busy) {
                CircularProgressIndicator(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                Text(
                    stringResource(R.string.login_checking),
                    Modifier.align(Alignment.CenterHorizontally),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (error != null) {
                Text(
                    stringResource(error.message),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

/** The collapsed paste fallback: one field and its submit button. */
@Composable
private fun TokenPaste(
    token: String,
    busy: Boolean,
    onChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
        OutlinedTextField(
            value = token,
            onValueChange = onChange,
            label = { Text(stringResource(R.string.login_token_label)) },
            singleLine = true,
            enabled = !busy,
            keyboardOptions =
                KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            onClick = onSubmit,
            enabled = !busy && token.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_TARGET),
        ) { Text(stringResource(R.string.login_token_submit)) }
    }
}
