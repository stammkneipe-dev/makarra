package dev.stammkneipe.makarra.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalLoading
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalTitle
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.programs.ProgramOverview

/**
 * The primer before the Health Connect sheet: what Makarra writes and reads (exactly `HealthPermissions`),
 * then one neutral "Weiter". After the sheet a status line and "Weiter" to the plan. Without Health Connect
 * (FOSS device, old Android) it says so and continues.
 */
@Composable
internal fun HealthStep(
    state: HealthStepState,
    request: () -> Unit,
    next: () -> Unit,
) {
    when {
        state.access == null -> JournalLoading(stringResource(R.string.onboarding_health_checking))
        state.access == HealthAccess.Unavailable -> {
            HealthStatus(R.string.onboarding_health_unavailable)
            PrimaryButton(R.string.onboarding_next, next)
        }
        state.asked -> {
            if (state.access is HealthAccess.Granted) {
                HealthStatus(R.string.onboarding_health_granted, R.drawable.ic_check)
            } else {
                HealthStatus(R.string.onboarding_health_denied)
            }
            PrimaryButton(R.string.onboarding_next, next)
        }
        else -> {
            Text(stringResource(R.string.onboarding_health_intro), style = MaterialTheme.typography.bodyLarge)
            JournalPanel {
                HealthScope(R.string.onboarding_health_write_title, R.string.health_rationale_write)
                HorizontalDivider(color = dashColors().hairline)
                HealthScope(R.string.onboarding_health_read_title, R.string.health_rationale_read)
            }
            Text(stringResource(R.string.health_rationale_never), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.onboarding_health_tap),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrimaryButton(R.string.onboarding_next, request)
        }
    }
}

@Composable
private fun HealthScope(
    title: Int,
    body: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
        JournalTitle(stringResource(title))
        Text(stringResource(body), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun HealthStatus(
    label: Int,
    icon: Int = R.drawable.ic_info,
) {
    JournalPanel {
        Row(horizontalArrangement = Arrangement.spacedBy(Dash.gap)) {
            Icon(painterResource(icon), contentDescription = null)
            Text(
                stringResource(label),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
internal fun PlanStep(
    suggestion: Program?,
    loading: Boolean,
    onOpen: (String) -> Unit,
    onLater: () -> Unit,
) {
    when {
        loading -> JournalLoading(stringResource(R.string.onboarding_plan_loading))
        suggestion == null -> {
            JournalPanel {
                Text(
                    stringResource(R.string.onboarding_plan_unavailable),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            PrimaryButton(R.string.onboarding_plan_later, onLater)
            return
        }
        else -> {
            Text(stringResource(R.string.onboarding_plan_intro), style = MaterialTheme.typography.bodyLarge)
            ProgramOverview(
                suggestion,
                stringResource(R.string.onboarding_plan_meta, suggestion.sessionsPerWeek, suggestion.weeks),
            )
            PrimaryButton(R.string.onboarding_plan_open) { onOpen(suggestion.id) }
        }
    }
    SecondaryButton(R.string.onboarding_plan_later, onLater)
}
