package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.dashColors

@Composable
internal fun SpontaneousSection(starts: KraftStarts) {
    Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        DashSectionTitle(stringResource(R.string.today_spontaneous))
        Surface(shape = Dash.cardRadius, color = MaterialTheme.colorScheme.surface) {
            Column {
                QuickStart(
                    title = stringResource(R.string.today_free),
                    hint = stringResource(R.string.today_free_hint),
                    start = starts.startFree,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_play),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp),
                    )
                }
                HorizontalDivider(Modifier.padding(horizontal = Dash.pad), color = dashColors().hairline)
                QuickStart(
                    title = stringResource(R.string.today_muscles),
                    hint = stringResource(R.string.today_muscles_hint),
                    start = starts.openBuilder,
                ) { BodyMapPreview(Modifier.fillMaxSize()) }
            }
        }
    }
}

@Composable
private fun QuickStart(
    title: String,
    hint: String,
    start: () -> Unit,
    art: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = start).padding(Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        Box(Modifier.size(Dash.touchTarget), contentAlignment = Alignment.Center) { art() }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
