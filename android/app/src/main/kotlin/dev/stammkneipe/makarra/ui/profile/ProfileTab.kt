package dev.stammkneipe.makarra.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.WeightText
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashMetric
import dev.stammkneipe.makarra.ui.DashNavRow
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.LocalTabOpen
import dev.stammkneipe.makarra.ui.ProgressRoute
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.LocalGymScope
import dev.stammkneipe.makarra.ui.initialsOf
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle
import dev.stammkneipe.makarra.ui.settings.SettingsDeps
import dev.stammkneipe.makarra.ui.settings.StudioRoute
import dev.stammkneipe.makarra.ui.settings.settingsTab
import dev.stammkneipe.makarra.ui.tracking.TrackingDeps
import dev.stammkneipe.makarra.ui.tracking.sessionTitle

/**
 * Profil: the round entry on every main page leads here, not to a tab. It shows the name and
 * initials, the weekly goal and real numbers, recent workouts with a link to Verlauf, and the ways
 * into Zielen/Profil bearbeiten, Studios and all of Einstellungen.
 */
fun profileTab(
    settings: SettingsDeps,
    tracking: TrackingDeps,
    onReplayOnboarding: () -> Unit = {},
): TabContent {
    val settingsContent = settingsTab(settings, onReplayOnboarding)
    return TabContent(
        start = { nav -> ProfileScreen(nav, settings, tracking) },
        routes = { nav ->
            composable(ProfileRoute.SETTINGS) { settingsContent.start(nav) }
            // The studio editor and its routes are opened from Einstellungen, now below Profil.
            settingsContent.routes?.invoke(this, nav)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun ProfileScreen(
    nav: NavHostController,
    settings: SettingsDeps,
    tracking: TrackingDeps,
) {
    val profile by produceState<Profile?>(null) { value = settings.profiles.profile() }
    val recent by
        produceState<List<Session>>(emptyList()) {
            value =
                tracking.mirror
                    .sessions()
                    .sortedByDescending { it.performedOn.iso }
                    .take(RECENT)
        }
    val openTab = LocalTabOpen.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.profile_title)) },
                navigationIcon = { BackButton({ nav.popBackStack() }) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        ProfileBody(
            profile = profile,
            recent = recent,
            links =
                ProfileLinks(
                    allTrainings = { openTab(AppDestination.Progress, ProgressRoute.HISTORY) },
                    edit = { nav.navigate(ProfileRoute.SETTINGS) },
                    studios = { nav.navigate(StudioRoute.LIST) },
                    settings = { nav.navigate(ProfileRoute.SETTINGS) },
                ),
            modifier = Modifier.padding(padding),
        )
    }
}

/** The four ways out of the profile page; defaults keep previews and tests short. */
class ProfileLinks(
    val allTrainings: () -> Unit = {},
    val edit: () -> Unit = {},
    val studios: () -> Unit = {},
    val settings: () -> Unit = {},
)

/** The profile page without its top bar or loaders, so the demo scene shows the same layout. */
@Composable
internal fun ProfileBody(
    profile: Profile?,
    recent: List<Session>,
    links: ProfileLinks = ProfileLinks(),
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dash.edge),
        verticalArrangement = Arrangement.spacedBy(Dash.section),
    ) {
        item { ProfileHeader(profile?.displayName) }
        item { ProfileNumbers(profile) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                DashSectionTitle(stringResource(R.string.profile_recent))
                DashCard {
                    if (recent.isEmpty()) {
                        Text(
                            stringResource(R.string.profile_no_trainings),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        recent.forEachIndexed { index, session ->
                            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            RecentRow(session)
                        }
                    }
                    DashNavRow(stringResource(R.string.profile_all_trainings), onClick = links.allTrainings)
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                DashSectionTitle(stringResource(R.string.profile_links))
                DashCard {
                    DashNavRow(stringResource(R.string.profile_edit), onClick = links.edit)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val gyms =
                        LocalGymScope.current
                            ?.selection
                            ?.gyms
                            .orEmpty()
                    DashNavRow(
                        stringResource(R.string.profile_studios),
                        supporting = gyms.firstOrNull { it.active }?.name,
                        onClick = links.studios,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    DashNavRow(stringResource(R.string.destination_settings), onClick = links.settings)
                }
            }
        }
    }
}

@Composable
private fun ProfileHeader(name: String?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(56.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    name?.let(::initialsOf).orEmpty(),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        }
        Column(Modifier.padding(start = Dash.pad), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
            Text(
                name ?: stringResource(R.string.profile_anonymous),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                stringResource(R.string.profile_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Only numbers the profile really has: the weekly goal and the latest bodyweight when present. */
@Composable
private fun ProfileNumbers(profile: Profile?) {
    if (profile == null) return
    DashCard {
        Row(horizontalArrangement = Arrangement.spacedBy(Dash.gap)) {
            DashMetric(
                value = profile.weeklyStrengthTarget.toString(),
                label = stringResource(R.string.profile_weekly_goal),
                modifier = Modifier.weight(1f),
            )
            profile.latestBodyweight?.let { weight ->
                DashMetric(
                    value = WeightText.display(weight.weightKg, currentLocale()),
                    label = stringResource(R.string.profile_bodyweight),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun RecentRow(session: Session) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
    ) {
        Text(sessionTitle(session), style = MaterialTheme.typography.bodyLarge)
        Text(
            dayTitle(session.performedOn, currentLocale()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val RECENT = 5
