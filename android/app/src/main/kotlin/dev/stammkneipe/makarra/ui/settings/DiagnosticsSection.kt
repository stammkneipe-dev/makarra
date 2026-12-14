package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import kotlinx.coroutines.delay

/** The "Über & Diagnose" items at the end of the settings list; nothing while no snapshot was read. */
fun LazyListScope.diagnosticsItems(snapshot: DiagnosticsSnapshot?) {
    if (snapshot == null) return
    item { Header(R.string.settings_diag_title) }
    item { DiagnosticsContent(snapshot) }
}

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
    DashCard {
        Column(
            Modifier.semantics { testTag = "settings-diagnostics" },
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            DiagRow(labels.app, snapshot.appText)
            DiagRow(labels.watchApp, snapshot.watchVersionText(labels))
            DiagRow(labels.watchConnected, snapshot.watchConnectedText(labels))
            DiagRow(labels.server, snapshot.serverText(labels))
            DiagRow(labels.lastSync, snapshot.lastSyncText(labels))
            DiagRow(labels.pending, snapshot.pendingText(labels))
            DiagRow(labels.parked, snapshot.parkedText(labels))
            DiagRow(labels.signIn, snapshot.signInText(labels))
            DiagRow(labels.os, snapshot.osVersion)
            DiagRow(labels.device, snapshot.deviceModel)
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
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DiagRow(
    label: String,
    value: String,
) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(label) },
        trailingContent = { Text(value) },
        modifier = Modifier.heightIn(min = 48.dp),
    )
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
