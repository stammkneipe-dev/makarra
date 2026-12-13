package dev.stammkneipe.makarra.ui.training

import android.Manifest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.MuscleVolume
import dev.stammkneipe.makarra.model.ProgressionOverview
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.RecordingEffects
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.PlanningFakeApi
import dev.stammkneipe.makarra.ui.planning.PlanningFakeMirror
import dev.stammkneipe.makarra.ui.planning.plan
import dev.stammkneipe.makarra.ui.stats.MUSCLES_JSON
import dev.stammkneipe.makarra.ui.stats.PROGRESSION_JSON
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.stats.StatsFakeApi
import dev.stammkneipe.makarra.ui.stats.decode
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Instant
import kotlin.test.assertTrue

/** Every route the overview does not use fails the test. */
private val unexpectedApi: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { _, method, _ ->
        throw AssertionError("unexpected API call ${method.name}")
    } as MakarraApi

/** The planning, program, and stats routes the Kraft overview reads, over the shared fakes. */
private class OverviewFakeApi(
    private val planning: PlanningFakeApi,
    private val stats: StatsFakeApi,
) : MakarraApi by unexpectedApi {
    override suspend fun plans(
        from: CalendarDate,
        to: CalendarDate,
    ) = planning.plans(from, to)

    override suspend fun templates() = planning.templates()

    override suspend fun programs(locale: String) = planning.programs(locale)

    override suspend fun currentProgramRun() = planning.currentProgramRun()

    override suspend fun weeks() = stats.weeks()

    override suspend fun progression(): ProgressionOverview = decode(PROGRESSION_JSON)

    override suspend fun muscleVolume(weeks: Int): MuscleVolume = decode(MUSCLES_JSON)
}

/**
 * The Kraft overview ordering (iOS `KraftLayout.todayFirst`): with nothing planned today and no
 * active program, the Today empty state comes before the stats and its free start begins a workout.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h1600dp")
class KraftOverviewTest {
    @get:Rule
    val compose = createComposeRule()

    private val planning = PlanningFakeApi()
    private val stats = StatsFakeApi()
    private val api = OverviewFakeApi(planning, stats)
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val model =
        LiveWorkoutViewModel(MemoryDraftStore(), DefaultWorkoutReducer(), clock, RecordingEffects())
    private val planningDeps =
        PlanningDeps(api, PlanningFakeMirror(api), clock, { "de" }) {}
    private val statsDeps = StatsDeps(api, onUnauthorized = {})

    @Before
    fun grantNotifications() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun emptyTodayComesFirstAndFreeStartStartsTheWorkout() {
        planning.plansReply = { emptyList() }
        setOverview()

        val todayTop =
            compose
                .onNodeWithText("Heute ist nichts geplant")
                .fetchSemanticsNode()
                .boundsInWindow.top
        val statsTop =
            compose
                .onAllNodesWithText("Kraft diese Woche")[0]
                .fetchSemanticsNode()
                .boundsInWindow.top
        assertTrue(todayTop < statsTop, "today $todayTop stats $statsTop")

        compose.onNodeWithText("Training starten").performClick()
        compose.waitForIdle()
        assertTrue(model.state.value is LiveState.Active, model.state.value.toString())
    }

    @Test
    fun plannedTodayComesAfterTheStats() {
        planning.plansReply = { listOf(plan("p1", "2026-12-08")) }
        setOverview()

        val statsTop =
            compose
                .onAllNodesWithText("Kraft diese Woche")[0]
                .fetchSemanticsNode()
                .boundsInWindow.top
        val todayTop =
            compose
                .onNodeWithText("Heute")
                .fetchSemanticsNode()
                .boundsInWindow.top
        assertTrue(statsTop < todayTop, "stats $statsTop today $todayTop")
        compose.onNodeWithText("Push").assertExists()
    }

    private fun setOverview() {
        compose.setContent {
            MakarraTheme {
                MakarraNav(
                    screens =
                        mapOf(
                            AppDestination.Kraft to
                                kraftTab(
                                    model,
                                    today = { CalendarDate("2026-12-08") },
                                    loadExercises = { emptyList() },
                                    planning = planningDeps,
                                    stats = statsDeps,
                                ),
                        ),
                )
            }
        }
        compose.waitForIdle()
    }
}
