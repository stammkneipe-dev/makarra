package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.dashColors

/** From this font scale the two spontaneous tiles stack instead of sharing a row. */
private const val STACK_TILES_FONT_SCALE = 1.5f
private val TILE_ART = 72.dp
private val TILE_ART_PADDING = 24.dp

/** "Spontan trainieren": free training and the muscle builder as two equal tiles, stacked at large text. */
@Composable
internal fun SpontaneousSection(starts: KraftStarts) {
    val stack = LocalDensity.current.fontScale >= STACK_TILES_FONT_SCALE
    Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        DashSectionTitle(stringResource(R.string.today_spontaneous))
        if (stack) {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                FreeTile(Modifier.fillMaxWidth(), starts.startFree)
                MuscleTile(Modifier.fillMaxWidth(), starts.openBuilder)
            }
        } else {
            // Both tiles take the taller one's height, so the labels line up.
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Dash.gap)) {
                FreeTile(Modifier.weight(1f).fillMaxHeight(), starts.startFree)
                MuscleTile(Modifier.weight(1f).fillMaxHeight(), starts.openBuilder)
            }
        }
    }
}

@Composable
private fun FreeTile(
    modifier: Modifier,
    start: () -> Unit,
) {
    DashCard(modifier, onClick = start) {
        TileContent(
            art = {
                Icon(
                    painterResource(R.drawable.ic_play),
                    contentDescription = null,
                    tint = dashColors().kraft,
                    modifier = Modifier.padding(TILE_ART_PADDING),
                )
            },
            title = stringResource(R.string.today_free),
            hint = stringResource(R.string.today_free_hint),
        )
    }
}

@Composable
private fun MuscleTile(
    modifier: Modifier,
    openBuilder: () -> Unit,
) {
    DashCard(modifier, onClick = openBuilder) {
        TileContent(
            art = { BodyMapPreview(Modifier.fillMaxSize()) },
            title = stringResource(R.string.today_muscles),
            hint = stringResource(R.string.today_muscles_hint),
        )
    }
}

/** Both tiles put the same art box over centered labels, so their heights and baselines match. */
@Composable
private fun TileContent(
    art: @Composable () -> Unit,
    title: String,
    hint: String,
) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        Box(Modifier.fillMaxWidth().height(TILE_ART), contentAlignment = Alignment.Center) { art() }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
