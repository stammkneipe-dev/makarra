package dev.stammkneipe.makarra.ui.onboarding

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard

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
    val checkingLabel = stringResource(R.string.onboarding_health_checking)
    when {
        // Availability is read once; until it lands the primer must not offer a sheet that may not exist.
        state.access == null ->
            DashCard(Modifier.semantics { contentDescription = checkingLabel }) {
                CircularProgressIndicator()
            }
        state.access == HealthAccess.Unavailable -> {
            Paragraphs(R.string.onboarding_health_unavailable)
            PrimaryButton(R.string.onboarding_next, next)
        }
        state.asked -> {
            val status =
                if (state.access is HealthAccess.Granted) {
                    R.string.onboarding_health_granted
                } else {
                    R.string.onboarding_health_denied
                }
            Text(
                stringResource(status),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            PrimaryButton(R.string.onboarding_next, next)
        }
        else -> {
            Paragraphs(R.string.onboarding_health_intro)
            SubHeading(R.string.onboarding_health_write_title)
            Paragraphs(R.string.health_rationale_write)
            SubHeading(R.string.onboarding_health_read_title)
            Paragraphs(R.string.health_rationale_read)
            Paragraphs(R.string.health_rationale_never, R.string.onboarding_health_tap)
            PrimaryButton(R.string.onboarding_next, request)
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
    val loadingLabel = stringResource(R.string.onboarding_plan_loading)
    when {
        loading ->
            DashCard(Modifier.semantics { contentDescription = loadingLabel }) {
                CircularProgressIndicator()
            }
        // No built-in program at all (list failed or empty): only "Später entscheiden".
        suggestion == null -> Unit
        else -> {
            Paragraphs(R.string.onboarding_plan_intro)
            DashCard {
                Text(suggestion.displayTitle, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.onboarding_plan_meta, suggestion.sessionsPerWeek, suggestion.weeks),
                    style = MaterialTheme.typography.bodyMedium,
                )
                suggestion.displayDescription?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            PrimaryButton(R.string.onboarding_plan_open) { onOpen(suggestion.id) }
        }
    }
    OutlinedButton(onClick = onLater, modifier = Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget)) {
        Text(stringResource(R.string.onboarding_plan_later))
    }
}
