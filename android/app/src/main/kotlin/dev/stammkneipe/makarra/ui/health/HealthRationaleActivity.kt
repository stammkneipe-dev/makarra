package dev.stammkneipe.makarra.ui.health

import android.content.ActivityNotFoundException
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalTitle
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.ProminentButton

/** The privacy policy the Play listing and this page share (ADR-022, PLAN.md section 14). */
const val PRIVACY_URL = "https://privacy.stammkneipe.dev/makarra/"

/**
 * Why Makarra asks for Health Connect (#166). Health Connect opens it from the privacy link of its permission
 * screen: `ACTION_SHOW_PERMISSIONS_RATIONALE` and, on Android 14+, the `VIEW_PERMISSION_USAGE` alias in the
 * manifest. It reads nothing and writes nothing.
 */
class HealthRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MakarraTheme {
                HealthRationale(onPolicy = ::openPolicy, onClose = ::finish)
            }
        }
    }

    private fun openPolicy() {
        try {
            CustomTabsIntent.Builder().build().launchUrl(this, PRIVACY_URL.toUri())
        } catch (ignored: ActivityNotFoundException) {
            // No browser: the page text above already says what is read and written.
        }
    }
}

@Composable
fun HealthRationale(
    onPolicy: () -> Unit,
    onClose: () -> Unit,
) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.pad),
        ) {
            JournalPanel {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Dash.gap),
                ) {
                    JournalTitle(stringResource(R.string.health_rationale_title), Modifier.weight(1f))
                    Image(
                        painterResource(R.drawable.share_plate_mark),
                        contentDescription = null,
                        modifier = Modifier.size(44.dp),
                    )
                }
                Text(stringResource(R.string.health_rationale_never), style = MaterialTheme.typography.bodyLarge)
            }
            Text(stringResource(R.string.health_rationale_write), style = MaterialTheme.typography.bodyLarge)
            HorizontalDivider()
            Text(stringResource(R.string.health_rationale_read), style = MaterialTheme.typography.bodyLarge)
            ProminentButton(onClick = onPolicy, modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget)) {
                Text(stringResource(R.string.health_rationale_policy), textAlign = TextAlign.Center)
            }
            OutlinedButton(
                onClick = onClose,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(stringResource(R.string.health_rationale_close))
            }
        }
    }
}
