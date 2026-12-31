package dev.stammkneipe.makarra.ui.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.WeightText
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashMetric
import dev.stammkneipe.makarra.ui.JournalBar
import dev.stammkneipe.makarra.ui.JournalLink
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalTitle
import dev.stammkneipe.makarra.ui.LocalTabOpen
import dev.stammkneipe.makarra.ui.ProgressRoute
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.TabContent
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
            JournalBar(stringResource(R.string.profile_title), onBack = { nav.popBackStack() }) {
                Image(
                    painterResource(R.drawable.share_plate_mark),
                    contentDescription = null,
                    modifier = Modifier.padding(end = Dash.gap).size(36.dp),
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        ProfileBody(
            profile = profile,
            recent = recent,
            modifier = Modifier.padding(padding),
            links =
                ProfileLinks(
                    allTrainings = { openTab(AppDestination.Progress, ProgressRoute.HISTORY) },
                    edit = { nav.navigate(ProfileRoute.SETTINGS) },
                    studios = { nav.navigate(StudioRoute.LIST) },
                    settings = { nav.navigate(ProfileRoute.SETTINGS) },
                ),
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
    modifier: Modifier = Modifier,
    links: ProfileLinks = ProfileLinks(),
) {
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dash.edge),
        verticalArrangement = Arrangement.spacedBy(Dash.section),
    ) {
        item {
            JournalPanel {
                ProfileIdentity(profile?.displayName)
                if (profile != null) {
                    HorizontalDivider()
                    ProfileNumbers(profile)
                }
                ProminentButton(
                    onClick = links.edit,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                ) { Text(stringResource(R.string.profile_edit), textAlign = TextAlign.Center) }
            }
        }
        item {
            JournalTitle(stringResource(R.string.profile_recent))
            if (recent.isEmpty()) {
                Text(
                    stringResource(R.string.profile_no_trainings),
                    modifier = Modifier.padding(vertical = Dash.gap),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                recent.forEach { session ->
                    RecentRow(session)
                    HorizontalDivider()
                }
            }
            JournalLink(stringResource(R.string.profile_all_trainings), onClick = links.allTrainings)
        }
        item {
            val gyms =
                LocalGymScope.current
                    ?.selection
                    ?.gyms
                    .orEmpty()
            JournalTitle(stringResource(R.string.profile_links))
            JournalLink(
                stringResource(R.string.profile_studios),
                supporting = gyms.firstOrNull { it.active }?.name,
                onClick = links.studios,
            )
            HorizontalDivider()
            JournalLink(stringResource(R.string.destination_settings), onClick = links.settings)
        }
    }
}

@Composable
private fun ProfileIdentity(name: String?) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!name.isNullOrBlank()) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.primary,
            ) {
                Box(
                    Modifier.sizeIn(minWidth = Dash.largeTarget, minHeight = Dash.largeTarget),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(initialsOf(name), Modifier.padding(Dash.row), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
            Text(
                name?.takeIf(String::isNotBlank) ?: stringResource(R.string.profile_anonymous),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
            )
            Text(
                stringResource(R.string.profile_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProfileNumbers(profile: Profile) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dash.gap)) {
        DashMetric(
            value = profile.weeklyStrengthTarget.toString(),
            label = stringResource(R.string.profile_weekly_goal),
            valueColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
        )
        profile.latestBodyweight?.let { weight ->
            DashMetric(
                value = WeightText.display(weight.weightKg, currentLocale()),
                label = stringResource(R.string.profile_bodyweight),
                modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
            )
        }
    }
}

@Composable
private fun RecentRow(session: Session) {
    FlowRow(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = Dash.pad),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(sessionTitle(session), Modifier.padding(end = Dash.gap), style = MaterialTheme.typography.bodyLarge)
        Text(
            dayTitle(session.performedOn, currentLocale()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val RECENT = 5
