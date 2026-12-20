package dev.stammkneipe.makarra.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.WidgetOpen
import dev.stammkneipe.makarra.ui.planning.PlanStarter
import dev.stammkneipe.makarra.ui.planning.planTab
import dev.stammkneipe.makarra.ui.profile.ProfileRoute
import dev.stammkneipe.makarra.ui.profile.profileTab
import dev.stammkneipe.makarra.ui.progress.ProgressDeps
import dev.stammkneipe.makarra.ui.progress.progressTab
import dev.stammkneipe.makarra.ui.training.ExerciseSources
import dev.stammkneipe.makarra.ui.training.kraftTab

/**
 * The navigation rework's demo states: the real shell and the real tab roots over in-process demo
 * deps (no network, no account, no persistence).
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
    val live = remember { demoLiveModel() }
    val today = { demoToday }
    val planning = remember { demoPlanningDeps() }
    val stats = remember { demoStatsDeps() }
    val tracking = remember { demoTrackingDeps() }
    val settings = remember { demoSettingsDeps() }
    MakarraNav(
        screens =
            mapOf(
                AppDestination.Today to remember { kraftTab(live, today, ExerciseSources(), planning, stats) },
                AppDestination.Plan to remember { planTab(planning, PlanStarter(live, today)) },
                AppDestination.Coach to remember { TabContent(start = { CoachDemo() }) },
                AppDestination.Progress to
                    remember { progressTab(ProgressDeps(stats, tracking, demoMeasurements)) },
            ),
        profile = remember { profileTab(settings, tracking) },
        profileName = { "Alex Beispiel" },
        open =
            when {
                profile -> WidgetOpen(AppDestination.Today, 1, ProfileRoute.ROOT)
                start != AppDestination.Today -> WidgetOpen(start, 1)
                else -> null
            },
    )
}
