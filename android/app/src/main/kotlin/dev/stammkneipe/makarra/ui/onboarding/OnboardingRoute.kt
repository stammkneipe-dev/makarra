package dev.stammkneipe.makarra.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.health.HealthConnect
import dev.stammkneipe.makarra.health.HealthPermissions
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.ui.Dash
import kotlinx.coroutines.launch

/**
 * The live onboarding over the shell: reads programs and Health Connect, launches the existing permission
 * sheet, and hands a chosen program to [onOpenProgram] after the weekly target was sent.
 */
@Composable
fun OnboardingRoute(
    controller: OnboardingController,
    health: suspend () -> HealthAccess,
    onOpenProgram: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var programs by remember { mutableStateOf<List<Program>?>(null) }
    var access by remember { mutableStateOf<HealthAccess?>(null) }
    val sheet =
        rememberLauncherForActivityResult(HealthConnect.permissionContract()) {
            scope.launch { access = health() }
        }
    LaunchedEffect(Unit) { access = health() }
    LaunchedEffect(Unit) { programs = controller.programs() }
    // System back leaves like "Überspringen"; the first run is marked seen either way.
    BackHandler { scope.launch { controller.skip() } }
    OnboardingFlow(
        OnboardingInputs(programs, access),
        OnboardingCallbacks(
            requestHealth = { sheet.launch(HealthPermissions.all) },
            skip = { scope.launch { controller.skip() } },
            finish = { result ->
                scope.launch {
                    controller.finish(result.frequency, result.equipment)
                    result.openProgram?.let(onOpenProgram)
                }
            },
            finishCoach = { scope.launch { controller.finishCoach() } },
        ),
    )
}

/** The Einstellungen row that opens the onboarding again (nothing is marked seen on a replay). */
@Composable
fun OnboardingEntry(onOpen: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.onboarding_settings_replay)) },
        supportingContent = { Text(stringResource(R.string.onboarding_settings_replay_hint)) },
        modifier = Modifier.heightIn(min = Dash.touchTarget).clickable(role = Role.Button, onClick = onOpen),
    )
}
