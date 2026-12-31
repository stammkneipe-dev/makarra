package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.AnnotatedString
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import kotlinx.coroutines.delay

/** "Über & Diagnose": installed versions and sync state, read-only, with a copy button for support. */
@Composable
internal fun DiagnosticsContent(snapshot: DiagnosticsSnapshot) {
    val labels = diagnosticsLabels()
    val clipboard = LocalClipboardManager.current
    var copied by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_MILLIS)
            copied = false
        }
    }
    Column(
        Modifier.semantics { testTag = "settings-diagnostics" },
        verticalArrangement = Arrangement.spacedBy(Dash.pad),
    ) {
        SettingsValue(labels.app, snapshot.appText)
        SettingsValue(labels.watchApp, snapshot.watchVersionText(labels))
        SettingsValue(labels.watchConnected, snapshot.watchConnectedText(labels))
        HorizontalDivider()
        SettingsValue(labels.server, snapshot.serverText(labels))
        SettingsValue(labels.lastSync, snapshot.lastSyncText(labels))
        SettingsValue(labels.pending, snapshot.pendingText(labels))
        SettingsValue(labels.parked, snapshot.parkedText(labels))
        HorizontalDivider()
        SettingsValue(labels.signIn, snapshot.signInText(labels))
        SettingsValue(labels.os, snapshot.osVersion)
        SettingsValue(labels.device, snapshot.deviceModel)
        WideButton(
            if (copied) R.string.settings_diag_copied else R.string.settings_diag_copy,
            onClick = {
                clipboard.setText(AnnotatedString(snapshot.summary(labels)))
                copied = true
            },
            modifier = Modifier.semantics { testTag = "settings-diagnostics-copy" },
        )
        Text(
            labels.footer,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun diagnosticsLabels(): DiagnosticsLabels =
    DiagnosticsLabels(
        title = stringResource(R.string.settings_diag_title),
        app = stringResource(R.string.settings_diag_app),
        watchApp = stringResource(R.string.settings_diag_watch_app),
        watchConnected = stringResource(R.string.settings_diag_watch_connected),
        server = stringResource(R.string.settings_diag_server),
        lastSync = stringResource(R.string.settings_diag_last_sync),
        pending = stringResource(R.string.settings_diag_pending),
        parked = stringResource(R.string.settings_diag_parked),
        signIn = stringResource(R.string.settings_diag_sign_in),
        os = stringResource(R.string.settings_diag_os),
        device = stringResource(R.string.settings_diag_device),
        copy = stringResource(R.string.settings_diag_copy),
        copied = stringResource(R.string.settings_diag_copied),
        unknown = stringResource(R.string.settings_diag_unknown),
        unavailable = stringResource(R.string.settings_diag_unavailable),
        never = stringResource(R.string.settings_diag_never),
        connected = stringResource(R.string.settings_diag_connected),
        notReachable = stringResource(R.string.settings_diag_not_reachable),
        appSession = stringResource(R.string.settings_diag_app_session),
        apiKey = stringResource(R.string.settings_diag_api_key),
        footer = stringResource(R.string.settings_diag_footer),
    )

private const val COPIED_MILLIS = 2_000L
