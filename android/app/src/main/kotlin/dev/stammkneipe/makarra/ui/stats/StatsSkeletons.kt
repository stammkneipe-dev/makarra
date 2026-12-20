package dev.stammkneipe.makarra.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.SkeletonBlock
import dev.stammkneipe.makarra.ui.SkeletonCircle
import dev.stammkneipe.makarra.ui.SkeletonGroup
import dev.stammkneipe.makarra.ui.SkeletonLine
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.rememberSkeletonVisible

private const val WEEK_BARS = 8
private const val FULL_WEIGHT = 1f
private const val RING_TEXT = 0.9f
private const val MUSCLE_BAR = 0.4f
private const val PROGRESSION_ROWS = 3
private const val MUSCLE_ROWS = 3

/** The week card of the stats screen: ring, target lines, and the eight bars. */
@Composable
internal fun WeekStatsSkeleton() {
    if (!rememberSkeletonVisible(loading = true)) return
    SkeletonGroup(modifier = Modifier.fillMaxWidth()) {
        DashCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonCircle(size = 72.dp)
                Column(Modifier.fillMaxWidth(RING_TEXT), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                    SkeletonLine(widthFraction = 0.7f, height = 16.dp)
                    SkeletonLine(widthFraction = 0.45f, height = 12.dp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Dash.unit)) {
                repeat(WEEK_BARS) {
                    SkeletonBlock(modifier = Modifier.weight(FULL_WEIGHT).height(48.dp))
                }
            }
        }
    }
}

/** The progression card: three exercise rows with their lift line. */
@Composable
internal fun ProgressionSkeleton() {
    if (!rememberSkeletonVisible(loading = true)) return
    SkeletonGroup(modifier = Modifier.fillMaxWidth()) {
        DashCard {
            repeat(PROGRESSION_ROWS) { index ->
                if (index > 0) HorizontalDivider(color = dashColors().hairline)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(FULL_WEIGHT), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                        SkeletonLine(widthFraction = 0.5f, height = 16.dp)
                        SkeletonLine(widthFraction = 0.35f, height = 10.dp)
                    }
                    SkeletonLine(widthFraction = 0.2f, height = 14.dp)
                }
            }
        }
    }
}

/** The muscle volume card: its rows and the small per-muscle bars. */
@Composable
internal fun MuscleStatsSkeleton() {
    if (!rememberSkeletonVisible(loading = true)) return
    SkeletonGroup(modifier = Modifier.fillMaxWidth()) {
        DashCard {
            repeat(MUSCLE_ROWS) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SkeletonLine(widthFraction = 0.35f, height = 16.dp, modifier = Modifier.weight(FULL_WEIGHT))
                    SkeletonBlock(modifier = Modifier.height(12.dp).fillMaxWidth(MUSCLE_BAR))
                }
            }
            SkeletonBlock(
                modifier = Modifier.fillMaxWidth().height(Dash.touchTarget),
                shape = MaterialTheme.shapes.medium,
            )
        }
    }
}
