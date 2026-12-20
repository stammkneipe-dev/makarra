package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.SkeletonBlock
import dev.stammkneipe.makarra.ui.SkeletonGroup
import dev.stammkneipe.makarra.ui.SkeletonLine
import dev.stammkneipe.makarra.ui.rememberSkeletonVisible

private const val CARD_ROWS = 2
private const val FULL_WEIGHT = 1f
private const val INFO_DOT = 0.08f
private const val TEMPLATE_BADGE = 0.2f
private const val TEMPLATE_ROWS = 2

/** One plan card placeholder: the date, title, count, origin, two exercises, and the start button. */
@Composable
internal fun PlanCardSkeleton() {
    DashCard {
        SkeletonLine(widthFraction = 0.28f, height = 12.dp)
        SkeletonLine(widthFraction = 0.6f, height = 22.dp)
        SkeletonLine(widthFraction = 0.4f, height = 12.dp)
        SkeletonLine(widthFraction = 0.34f, height = 12.dp)
        repeat(CARD_ROWS) {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SkeletonLine(widthFraction = 0.45f, height = 16.dp, modifier = Modifier.weight(FULL_WEIGHT))
                    SkeletonBlock(
                        modifier =
                            Modifier
                                .height(20.dp)
                                .fillMaxWidth(INFO_DOT),
                    )
                }
                SkeletonLine(widthFraction = 0.3f, height = 10.dp)
            }
        }
        SkeletonBlock(
            modifier = Modifier.fillMaxWidth().height(Dash.touchTarget),
            shape = MaterialTheme.shapes.medium,
        )
    }
}

/** The plan list on a cold load; the week strip above it stays real. */
@Composable
internal fun PlanListSkeleton(count: Int = CARD_ROWS) {
    if (!rememberSkeletonVisible(loading = true)) return
    SkeletonGroup(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            repeat(count) { PlanCardSkeleton() }
        }
    }
}

/** One template or routine row placeholder with its title and days line. */
@Composable
internal fun PlanTemplateSkeleton(count: Int = TEMPLATE_ROWS) {
    if (!rememberSkeletonVisible(loading = true)) return
    SkeletonGroup(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
            repeat(count) {
                DashCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(FULL_WEIGHT), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                            SkeletonLine(widthFraction = 0.4f, height = 16.dp)
                            SkeletonLine(widthFraction = 0.25f, height = 10.dp)
                        }
                        SkeletonBlock(modifier = Modifier.height(24.dp).fillMaxWidth(TEMPLATE_BADGE))
                    }
                    SkeletonLine(
                        widthFraction = 0.55f,
                        height = 10.dp,
                        modifier = Modifier.padding(top = Dash.unit),
                    )
                }
            }
        }
    }
}
