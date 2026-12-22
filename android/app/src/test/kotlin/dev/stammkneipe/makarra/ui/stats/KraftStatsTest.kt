package dev.stammkneipe.makarra.ui.stats

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.MuscleSummary
import dev.stammkneipe.makarra.model.Progression
import dev.stammkneipe.makarra.model.RepeatSet
import dev.stammkneipe.makarra.model.RepeatTarget
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.widget.WidgetRefresher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** #164 acceptance: fixture JSON renders as sent, each suggestion has a label, nothing is recomputed. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de")
class KraftStatsTest {
    @get:Rule
    val compose = createComposeRule()

    private val api = StatsFakeApi()
    private val res = ApplicationProvider.getApplicationContext<android.content.Context>().resources

    @Test
    fun aFixtureWeeksResponseRendersStrengthSessionsAndTheTarget() {
        val weeks = decode<WeeksResponse>(WEEKS_JSON)
        compose.setContent { MakarraTheme { WeekChart(weeks) } }

        // The current week is the last one the server sent: 2 strength sessions of a target of 3,
        // shown as the ring fraction with the week title beside it.
        compose.onNodeWithText("2/3").assertExists()
        compose.onNodeWithText("Kraft diese Woche").assertExists()
        compose.onNodeWithText("Ziel: 3 pro Woche").assertExists()
        compose.onNodeWithText("Rad 2 · Schwimmen 1").assertExists()
    }

    @Test
    fun aYearOfWeeksLabelsOnlyTheLastEight() {
        val start = java.time.LocalDate.parse("2025-12-22")
        val year =
            (0 until 52).map { i ->
                val monday = start.plusWeeks(i.toLong())
                WeekStat(
                    weekStart = CalendarDate(monday.toString()),
                    weekEnd = CalendarDate(monday.plusDays(6).toString()),
                    strengthSessions = 1,
                    bikeSessions = 0,
                    metTarget = false,
                )
            }
        compose.setContent { MakarraTheme { WeekChart(WeeksResponse(target = 3, weeks = year)) } }

        compose.onAllNodesWithText("KW", substring = true).assertCountEquals(8)
        compose.onNodeWithText("KW 51").assertExists()
        compose.onNodeWithText("KW 1").assertDoesNotExist()
    }

    @Test
    fun emptyWeeksIsAnEmptyChartNotACrash() {
        compose.setContent { MakarraTheme { WeekChart(WeeksResponse(target = 4, weeks = emptyList())) } }

        compose.onNodeWithText("0/4").assertExists()
    }

    @Test
    fun everyProgressionVariantHasANonEmptyLabel() {
        val variants =
            listOf(
                Progression.NoHistory(sets = 3, reps = 8),
                Progression.AddWeight(weightKg = 82.5, reps = 5, sets = 3),
                Progression.AddReps(weightKg = 60.0, targets = listOf(RepeatTarget(1, 9))),
                Progression.Repeat(sets = listOf(RepeatSet(1, 8, 60.0))),
                Progression.Repeat(sets = listOf(RepeatSet(1, 1, 0.0, durationS = 45))),
            )
        variants.forEach { assertTrue(it.label(res).isNotBlank(), it.toString()) }
        assertEquals("82,5 kg bei 3 × 5", variants[1].label(res))
    }

    @Test
    fun loadCallsTheThreeRoutesAndKeepsTheServerValues() =
        runTest {
            val seen = mutableListOf<WeeksResponse>()
            val model = KraftStatsViewModel(api, onWeeks = { seen += it })

            model.load()

            assertEquals(listOf("weeks", "progression", "muscleVolume 8"), api.calls)
            val state = model.state.value
            val weeks = assertIs<Load.Ready<WeeksResponse>>(state.weeks).value
            assertEquals(listOf(3, 1, 2), weeks.weeks.map { it.strengthSessions })
            assertEquals(listOf(weeks), seen)
            val progress = assertIs<Load.Ready<List<*>>>(state.progression).value
            assertEquals(2, progress.size)
            // The unknown muscle `neck` is dropped by the decoder, not by the screen.
            val muscles = assertIs<Load.Ready<List<MuscleSummary>>>(state.muscles).value
            assertEquals(listOf(Muscle.Chest, Muscle.Triceps), muscles.map { it.muscle })
            assertEquals(9.5, muscles.first().currentSets)
        }

    @Test
    fun aRefreshKeepsTheShownStatsUntilTheAnswer() =
        runTest {
            val model = KraftStatsViewModel(api)
            model.load()
            val shown = model.state.value
            val gate = CompletableDeferred<Unit>()
            api.weeksReply = {
                gate.await()
                decode(WEEKS_JSON)
            }

            val job = launch { model.load() }
            // Still the old values while the refresh runs: no skeleton over cached stats.
            assertEquals(shown, model.state.value)

            gate.complete(Unit)
            job.join()
            assertEquals(shown, model.state.value)
        }

    @Test
    fun aSuccessfulWeekRefreshFeedsTheWidgets() =
        runTest {
            val seen = mutableListOf<WeeksResponse>()
            val widgets =
                object : WidgetRefresher {
                    override suspend fun week(response: WeeksResponse) {
                        seen += response
                    }

                    override suspend fun weight(trend: TrendResponse) = Unit
                }
            val model = KraftStatsViewModel(api, widgets = widgets)

            model.load()

            val shown = seen.single()
            assertEquals(2, shown.weeks.last().strengthSessions)
            assertEquals(3, shown.target)
        }

    @Test
    fun aFailedSectionLeavesTheOthers() =
        runTest {
            api.progressionReply = { throw ApiFailure.Network(IOException("offline")) }
            val model = KraftStatsViewModel(api)

            model.load()

            assertIs<Load.Ready<*>>(model.state.value.weeks)
            assertIs<Load.Failed>(model.state.value.progression)
            assertIs<Load.Ready<*>>(model.state.value.muscles)
        }

    // A tall screen, so the lazy list composes every row of the fixture.
    @Config(qualifiers = "de-w411dp-h2400dp")
    @Test
    fun theProgressionListShowsTheE1rmOnlyWhenSent() =
        runTest {
            val model = KraftStatsViewModel(api)
            model.load()
            val loaded = model.state.value
            compose.setContent { MakarraTheme { KraftStatsScreen(loaded, onOpen = {}, onBack = {}) } }

            compose.onNodeWithText("Bankdrücken").assertExists()
            compose.onNodeWithText("e1RM 93,3 kg", substring = true).assertExists()
            compose.onNodeWithText("82,5 kg bei 3 × 5", substring = true).assertExists()
            // Plank has `last_e1rm_kg: null`: only the bench row has an e1RM line.
            compose.onAllNodesWithText("\ne1RM", substring = true).assertCountEquals(1)
            compose.onNodeWithText("Bestes e1RM · Bankdrücken · 93,3 kg").assertExists()
            compose.onAllNodesWithText("e1RM", substring = true).assertCountEquals(2)
            compose.onNodeWithText("Zuletzt: 60 s\n1:00 halten, dann länger").assertExists()
            compose.onNodeWithText("Brust").assertExists()
        }

    @Test
    fun anUnknownExerciseIsGone() =
        runTest {
            api.historyReply = { throw ApiFailure.NotFound(ErrorBody(ErrorCode.NotFound, "Exercise not found.", null)) }
            val model = ExerciseStatsViewModel("nope", api)

            model.load()

            assertEquals(ExerciseStatsState.Gone, model.state.value)
        }

    @Test
    fun noFunctionInUiStatsMultipliesWeightByReps() {
        val sources = File("src/main/kotlin/dev/stammkneipe/makarra/ui/stats").listFiles().orEmpty()
        assertTrue(sources.isNotEmpty())
        val product = Regex("""(weightKg\s*\*\s*\w*\.?reps|reps\s*\*\s*\w*\.?weightKg)""", RegexOption.IGNORE_CASE)
        sources.forEach { file -> assertTrue(product.find(file.readText()) == null, file.name) }
    }

    @Test
    fun everyStatsKeyShipsInAllThreeLanguages() = assertKeysShip("stats_")
}
