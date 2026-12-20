package dev.stammkneipe.makarra.demo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.LocalProfileAccess
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.WidgetOpen
import dev.stammkneipe.makarra.ui.ai.CoachBubble
import dev.stammkneipe.makarra.ui.ai.CoachSignature
import dev.stammkneipe.makarra.ui.ai.UserBubble
import dev.stammkneipe.makarra.ui.ai.coachMarkdown
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanListScreen
import dev.stammkneipe.makarra.ui.planning.PlanListState
import dev.stammkneipe.makarra.ui.planning.PlanSummary
import dev.stammkneipe.makarra.ui.planning.planWeekOverview
import dev.stammkneipe.makarra.ui.profile.ProfileBody
import dev.stammkneipe.makarra.ui.profile.ProfileLinks
import dev.stammkneipe.makarra.ui.profile.ProfileRoute
import dev.stammkneipe.makarra.ui.progress.ProgressPicker
import dev.stammkneipe.makarra.ui.progress.ProgressSection
import dev.stammkneipe.makarra.ui.stats.KraftStatsBody
import dev.stammkneipe.makarra.ui.stats.WeekChart
import dev.stammkneipe.makarra.ui.tracking.HistoryBody
import dev.stammkneipe.makarra.ui.tracking.HistoryState
import dev.stammkneipe.makarra.ui.training.KraftStarts
import dev.stammkneipe.makarra.ui.training.SpontaneousSection

/**
 * The navigation rework's demo states: the real shell with the real tab roots over seeded data.
 * `scene` stays a plain string so the debug host can hand it in from an intent extra.
 */
object NavScenes {
    const val TODAY = "nav_today"
    const val PLAN = "nav_plan"
    const val COACH = "nav_coach"
    const val PROGRESS = "nav_progress"
    const val PROFILE = "nav_profile"

    val all = setOf(TODAY, PLAN, COACH, PROGRESS, PROFILE)
}

/** The real shell, opened on [start]; Profil opens as the route it is, not as a fifth tab. */
@Composable
fun NavScene(
    start: AppDestination,
    profile: Boolean = false,
) {
    MakarraNav(
        screens =
            mapOf(
                AppDestination.Today to TabContent(start = { TodayDemo() }),
                AppDestination.Plan to TabContent(start = { PlanDemo() }),
                AppDestination.Coach to TabContent(start = { CoachDemo() }),
                AppDestination.Progress to TabContent(start = { ProgressDemo() }),
            ),
        profile = TabContent(start = { ProfileDemo() }),
        profileName = { "Alex Beispiel" },
        open =
            when {
                profile -> WidgetOpen(AppDestination.Today, 1, ProfileRoute.ROOT)
                start != AppDestination.Today -> WidgetOpen(start, 1)
                else -> null
            },
    )
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun TodayDemo() {
    val plan = storePlan()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.destination_today)) },
                actions = { LocalProfileAccess.current?.invoke() },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.section),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                    DashSectionTitle(stringResource(R.string.kraft_today_section))
                    DashCard {
                        PlanSummary(plan)
                        ProminentButton(
                            onClick = {},
                            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                        ) { Text(stringResource(R.string.planning_start)) }
                    }
                }
            }
            item { SpontaneousSection(KraftStarts(startFree = {}, openBuilder = {})) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
                    DashSectionTitle(stringResource(R.string.kraft_week_title))
                    DashCard { WeekChart(storeWeeks()) }
                }
            }
        }
    }
}

@Composable
private fun PlanDemo() {
    val today = CalendarDate("2026-12-14")
    val state =
        PlanListState(
            today = today,
            plans = Load.Ready(listOf(storePlan())),
            templates = Load.Ready(listOf(storeTemplate())),
        )
    PlanListScreen(
        state = state,
        actions = StorePlanActions,
        week = { planWeekOverview(state, onNewPlan = {}, onStart = {}) },
    )
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun CoachDemo() {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.destination_coach)) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(Dash.edge)) {
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UserBubble("Ich habe heute nur 20 Minuten. Was lohnt sich?")
                CoachSignature()
                CoachBubble {
                    Text(
                        coachMarkdown(
                            "Dann ein kurzer Ganzkörper-Reiz: Kniebeuge, Liegestütz und Rudern, " +
                                "je zwei Sätze. Das hält die Woche zusammen, ohne dich zu überziehen.",
                        ),
                    )
                }
                UserBubble("Und was trage ich beim nächsten Mal ein?")
                CoachSignature()
                CoachBubble {
                    Text(
                        coachMarkdown(
                            "Nimm die schwersten Sätze von heute und geh nächste Woche **2,5 kg** höher, " +
                                "wenn alle Wiederholungen sauber waren.",
                        ),
                    )
                }
            }
            OutlinedTextField(
                value = "",
                onValueChange = {},
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.ai_prompt)) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun ProgressDemo() {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.destination_progress)) },
                actions = { LocalProfileAccess.current?.invoke() },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            ProgressPicker(ProgressSection.Overview, onSelect = {})
            KraftStatsBody(storeStats(), onOpen = {}, modifier = Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun ProfileDemo() {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.profile_title)) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        ProfileBody(
            profile =
                Profile(
                    displayName = "Alex Beispiel",
                    heightCm = 182,
                    weeklyStrengthTarget = 3,
                    latestBodyweight = null,
                ),
            recent =
                listOf(
                    storeSession("demo-1", "2026-12-14", "Oberkörper A"),
                    storeSession("demo-2", "2026-12-11", "Beine B"),
                ),
            links = ProfileLinks(),
            modifier = Modifier.padding(padding),
        )
    }
}

/** History kept for the Progress demo's Verlauf state. */
@Composable
internal fun HistoryDemo() {
    HistoryBody(
        state =
            HistoryState(
                sessions =
                    Load.Ready(
                        listOf(
                            storeSession("hist-1", "2026-12-14", "Oberkörper A"),
                            storeSession("hist-2", "2026-12-11", "Beine B"),
                        ),
                    ),
            ),
        actions = StoreHistoryActions,
    )
}
