package dev.stammkneipe.makarra.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure

/** The fallback update page: FOSS builds are not in Play, so their updates come from GitHub. */
const val RELEASES_URL = "https://github.com/stammkneipe-dev/makarra/releases"

/**
 * The blocking 426 screen (ADR-027). No dismiss and no sign-out: the token, the outbox, and drafts
 * stay, and the next launch after an update continues where this one stopped.
 */
@Composable
fun UpdateRequiredScreen(
    update: ApiFailure.ClientOutdated,
    onOpenStore: (String) -> Unit,
) {
    val store = update.body.details?.storeUrl ?: RELEASES_URL

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.update_required_title),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(R.string.update_required_body),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            Text(
                update.body.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClick = { onOpenStore(store) }) {
                Text(stringResource(R.string.update_required_action))
            }
        }
    }
}
