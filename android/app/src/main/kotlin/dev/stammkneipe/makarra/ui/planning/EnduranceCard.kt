package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.EnduranceDiscipline
import dev.stammkneipe.makarra.model.EnduranceFormat
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.EnduranceStep
import dev.stammkneipe.makarra.model.EnduranceSummary
import dev.stammkneipe.makarra.model.EnduranceTargetValue
import dev.stammkneipe.makarra.model.resolve
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.dashColors

/**
 * A read-only endurance unit in Plan and Heute: discipline, title, blocks with steps and totals.
 * Starting and executing stay out until a later contract; strength plans are unaffected.
 */
@Composable
fun EndurancePlanCard(
    plan: EndurancePlan,
    modifier: Modifier = Modifier,
    ftpW: Int? = null,
    showsDate: Boolean = false,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dash.row)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(R.drawable.ic_tab_tracking),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(disciplineLabel(plan.discipline)),
                Modifier.padding(start = Dash.row).weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showsDate) {
                Text(
                    dayTitle(plan.plannedOn, currentLocale()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(plan.title, style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content))
        plan.recipe.blocks.forEach { block ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = Dash.unit),
                horizontalArrangement = Arrangement.spacedBy(Dash.gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (block.repeatCount > 1) {
                    Text(
                        stringResource(R.string.endurance_repeat, block.repeatCount),
                        Modifier.background(dashColors().stepper, Dash.controlRadius).padding(Dash.gap),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                    block.steps.forEach { step -> EnduranceStepLine(step, ftpW) }
                }
            }
        }
        plan.summary?.let { summary ->
            HorizontalDivider(color = dashColors().hairline)
            Text(
                summaryLine(summary),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        plan.notes?.takeIf { it.isNotBlank() }?.let { notes ->
            Text(
                notes,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The endurance units of the displayed range or day; empty on a Worker without them. */
internal fun enduranceShown(
    state: PlanListState,
    flags: PlanListFlags,
): List<EndurancePlan> {
    val all = (state.endurancePlans as? Load.Ready)?.value ?: return emptyList()
    return flags.selectedDay?.let { day -> all.filter { it.plannedOn == day } } ?: all
}

/** Read-only endurance units of the displayed range or day, hidden on a Worker without them. */
internal fun LazyListScope.endurancePlans(
    state: PlanListState,
    flags: PlanListFlags,
) {
    val shown = enduranceShown(state, flags)
    if (shown.isEmpty()) return
    item { DashSectionTitle(stringResource(R.string.endurance_title)) }
    items(shown, key = { "endurance-${it.id}" }) { plan ->
        EndurancePlanCard(plan, showsDate = flags.selectedDay == null)
    }
}

@Composable
private fun EnduranceStepLine(
    step: EnduranceStep,
    ftpW: Int?,
) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(roleLabel(step.role)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            listOfNotNull(EnduranceFormat.measure(step), targetText(step.target.resolve(ftpW)))
                .joinToString(" · "),
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun targetText(value: EnduranceTargetValue?): String? =
    when (value) {
        is EnduranceTargetValue.Pace ->
            if (value.per100M) {
                stringResource(R.string.endurance_pace_100m, EnduranceFormat.pace(value.seconds))
            } else {
                stringResource(R.string.endurance_pace_km, EnduranceFormat.pace(value.seconds))
            }
        is EnduranceTargetValue.FtpPercent ->
            value.watts?.let { stringResource(R.string.endurance_ftp_watts, value.percent, it) }
                ?: stringResource(R.string.endurance_ftp_percent, value.percent)
        is EnduranceTargetValue.HeartRateZone -> stringResource(R.string.endurance_hr_zone, value.zone)
        is EnduranceTargetValue.Rpe -> stringResource(R.string.endurance_rpe, value.value)
        null -> null
    }

@Composable
private fun summaryLine(summary: EnduranceSummary): String {
    val parts = mutableListOf(stringResource(R.string.endurance_total, EnduranceFormat.clock(summary.totalS)))
    if (summary.workS > 0) parts += stringResource(R.string.endurance_work, EnduranceFormat.clock(summary.workS))
    if (summary.recoveryS > 0) {
        parts += stringResource(R.string.endurance_recovery, EnduranceFormat.clock(summary.recoveryS))
    }
    val frame = summary.warmupS + summary.cooldownS
    if (frame > 0) parts += stringResource(R.string.endurance_frame, EnduranceFormat.clock(frame))
    summary.totalM?.let { parts += EnduranceFormat.meters(it) }
    return parts.joinToString(" · ")
}

private fun disciplineLabel(discipline: EnduranceDiscipline): Int =
    when (discipline) {
        EnduranceDiscipline.Run -> R.string.endurance_run
        EnduranceDiscipline.Bike -> R.string.endurance_bike
        EnduranceDiscipline.Swim -> R.string.endurance_swim
    }

private fun roleLabel(role: String): Int =
    when (role) {
        "warmup" -> R.string.endurance_role_warmup
        "recovery" -> R.string.endurance_role_recovery
        "cooldown" -> R.string.endurance_role_cooldown
        else -> R.string.endurance_role_work
    }
