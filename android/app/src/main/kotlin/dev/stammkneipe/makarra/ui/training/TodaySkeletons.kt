package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import dev.stammkneipe.makarra.ui.rememberSkeletonVisible

private const val PLAN_EXERCISES = 2

/** Heute's plan card cold load: the title block, a program line, two exercises, and start. */
@Composable
internal fun TodayPlanSkeleton() {
    if (!rememberSkeletonVisible(loading = true)) return
    SkeletonGroup(modifier = Modifier.fillMaxWidth()) {
        DashCard {
            SkeletonLine(widthFraction = 0.3f, height = 12.dp)
            SkeletonLine(widthFraction = 0.55f, height = 22.dp)
            SkeletonLine(widthFraction = 0.35f, height = 12.dp)
            repeat(PLAN_EXERCISES) {
                Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                    SkeletonLine(widthFraction = 0.45f, height = 16.dp)
                    SkeletonLine(widthFraction = 0.28f, height = 10.dp)
                }
            }
            SkeletonBlock(
                modifier = Modifier.fillMaxWidth().height(Dash.touchTarget),
                shape = MaterialTheme.shapes.medium,
            )
        }
    }
}

/** The program card before its run was read once; it keeps the section title. */
@Composable
internal fun ProgramSectionSkeleton() {
    if (!rememberSkeletonVisible(loading = true)) return
    Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        SkeletonGroup(modifier = Modifier.fillMaxWidth()) {
            DashCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SkeletonLine(widthFraction = 0.45f, height = 22.dp, modifier = Modifier.weight(1f))
                    SkeletonCircle(size = 24.dp)
                }
                SkeletonLine(widthFraction = 0.5f, height = 12.dp)
                SkeletonLine(widthFraction = 0.5f, height = 6.dp)
                SkeletonLine(widthFraction = 0.55f, height = 16.dp)
                SkeletonLine(widthFraction = 0.3f, height = 10.dp)
                SkeletonBlock(
                    modifier = Modifier.fillMaxWidth().height(Dash.touchTarget),
                    shape = MaterialTheme.shapes.medium,
                )
            }
        }
    }
}
