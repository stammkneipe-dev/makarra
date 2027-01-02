package dev.stammkneipe.makarra.ui.login

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.auth.LoginError
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalLoading
import dev.stammkneipe.makarra.ui.JournalPage
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalPanelHeading
import dev.stammkneipe.makarra.ui.ProminentButton

private const val EXPANDED_ROTATION = 180f

/** Session restore can involve a network check. No sign-in action until it resolves. */
@Composable
internal fun RestoringSession() {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Dash.edge),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Dash.edge, Alignment.CenterVertically),
        ) {
            Image(painterResource(R.drawable.share_plate_mark), null, Modifier.size(80.dp))
            val label = stringResource(R.string.skeleton_loading)
            CircularProgressIndicator(Modifier.size(Dash.section).semantics { contentDescription = label })
        }
    }
}

/** The account in a Custom Tab remains first; the API-token fallback is collapsed initially. */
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
        JournalPage(stringResource(R.string.login_title), padding, Modifier.imePadding()) {
            AccountPanel(busy, onBrowser)
            if (busy) JournalLoading(stringResource(R.string.login_checking))
            if (error != null) LoginFailure(error)
            TokenDisclosure(showsToken) { showsToken = !showsToken }
            AnimatedVisibility(showsToken) {
                TokenPaste(token, busy, onChange = { token = it }, onSubmit = submit)
            }
        }
    }
}

@Composable
private fun AccountPanel(
    busy: Boolean,
    onBrowser: () -> Unit,
) {
    JournalPanel {
        JournalPanelHeading(stringResource(R.string.app_name))
        Text(stringResource(R.string.login_intro), style = MaterialTheme.typography.bodyLarge)
    }
    ProminentButton(
        onClick = onBrowser,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget),
    ) {
        Text(
            stringResource(R.string.login_browser),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
    Text(
        stringResource(R.string.login_providers),
        Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun LoginFailure(error: LoginError) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        Icon(painterResource(R.drawable.ic_info), null, tint = MaterialTheme.colorScheme.error)
        Text(
            stringResource(error.message),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun TokenDisclosure(
    expanded: Boolean,
    toggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dash.largeTarget)
            .clickable(role = Role.Button, onClick = toggle)
            .semantics {
                if (expanded) {
                    collapse {
                        toggle()
                        true
                    }
                } else {
                    expand {
                        toggle()
                        true
                    }
                }
            }.padding(vertical = Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        Text(
            stringResource(R.string.login_token_section),
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
        )
        Icon(
            painterResource(R.drawable.ic_expand),
            contentDescription = null,
            modifier = Modifier.rotate(if (expanded) EXPANDED_ROTATION else 0f),
        )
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
    Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        OutlinedTextField(
            value = token,
            onValueChange = onChange,
            label = { Text(stringResource(R.string.login_token_label)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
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
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget),
            shape = Dash.controlRadius,
        ) { Text(stringResource(R.string.login_token_submit), textAlign = TextAlign.Center) }
    }
}
