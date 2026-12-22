package dev.stammkneipe.makarra.ui.stats

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stammkneipe.makarra.model.ExerciseHistory
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.MuscleVolume
import dev.stammkneipe.makarra.ui.MakarraTheme
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The exercise "Verlauf" chart and the per-muscle weekly chart, both from fixture JSON as the server sends it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h2400dp")
class StatsChartsTest {
    @get:Rule
    val compose = createComposeRule()

    private val api = StatsFakeApi().apply { historyReply = { decode(HISTORY_JSON) } }

    @Test
    fun pointsAreTheHeaviestSetPerSessionOldestFirstWithTheServersE1rm() {
        val points = progressPoints(decode<ExerciseHistory>(HISTORY_JSON))

        assertEquals(listOf("2026-11-30", "2026-12-08"), points.map { it.date })
        // 82.5 × 3 beats 80 × 6 on weight; the warm-up 100 kg list is ignored.
        assertEquals(listOf(80.0 to 5, 82.5 to 3), points.map { it.weightKg to it.reps })
        assertEquals(listOf(null, 92.0), points.map { it.e1rmKg })
    }

    @Test
    fun theChartSitsAboveTheBestsAndSwitchesToTheE1rm() =
        runTest {
            val model = ExerciseStatsViewModel("bench", api)
            model.load()
            val state = model.state.value
            compose.setContent { MakarraTheme { ExerciseStatsScreen(state, onBack = {}) } }

            val chart = hasContentDescription("Schwerster Satz: 2026-11-30: 80 kg; 2026-12-08: 82,5 kg")
            compose.onNode(chart).assertExists()
            val chartTop =
                compose
                    .onNode(chart)
                    .fetchSemanticsNode()
                    .positionInRoot.y
            val bestsTop =
                compose
                    .onNodeWithText("Bestleistungen")
                    .fetchSemanticsNode()
                    .positionInRoot.y
            assert(chartTop < bestsTop) { "chart $chartTop must sit above the bests $bestsTop" }

            compose.onNodeWithText("Geschätztes 1RM").performClick()
            // Only the session with a server e1RM is plotted; nothing is estimated on the device.
            compose.onNode(hasContentDescription("Geschätztes 1RM: 2026-12-08: 92 kg")).assertExists()
        }

    @Test
    fun muscleWeeksComeFromTheServerRowsWithZeroForAMissingMuscle() {
        val volume = decode<MuscleVolume>(MUSCLE_WEEKS_JSON)

        val chest = muscleWeekPoints(volume.weeks, Muscle.Chest)
        assertEquals(listOf(48, 49, 50), chest.map { it.week })
        assertEquals(listOf(8.0, 0.0, 12.5), chest.map { it.sets })
        assertEquals(4200, chest.last().tonnageKg)
    }

    @Test
    fun aMuscleRowOpensItsWeeklyChartAndThePickerSwitchesMuscle() =
        runTest {
            api.muscleReply = { decode(MUSCLE_WEEKS_JSON) }
            val model = KraftStatsViewModel(api)
            model.load()
            val state = model.state.value
            compose.setContent { MakarraTheme { KraftStatsScreen(state, onOpen = {}, onBack = {}) } }

            compose.onNodeWithText("Brust").performClick()

            val chest = "Brust: KW 48: 8,0 Sätze; KW 49: 0,0 Sätze; KW 50: 12,5 Sätze"
            compose.onNode(hasContentDescription(chest)).assertExists()
            compose.onNodeWithText("Diese Woche: 4200 kg bewegt", substring = true).assertExists()
            compose.onNodeWithText("oft 10–20 Sätze", substring = true).assertExists()

            compose.onNode(hasContentDescription("Muskelgruppe: Brust")).performClick()
            // The menu item, not the Trizeps row under the sheet.
            compose.onNode(hasText("Trizeps") and !hasText("Sätze", substring = true)).performClick()
            val triceps = "Trizeps: KW 48: 0,0 Sätze; KW 49: 3,0 Sätze; KW 50: 4,5 Sätze"
            compose.onNode(hasContentDescription(triceps)).assertExists()
        }
}

private const val SET = """"duration_s":null,"distance_m":null,"level":null,"warmup":false"""

internal const val HISTORY_JSON = """
{"exercise":{"id":"bench","user_id":null,"name":"Bench press","muscle_group":"chest","kind":"strength",
  "video_url":null,"name_de":"Bankdrücken","instructions":[],"instructions_de":[],"display_name":"Bankdrücken",
  "display_instructions":[],"image_count":0,"created_at":"2026-01-01T00:00:00Z","muscles":[],"equipment":null,
  "notes":null,"archived_at":null,"measure":"reps"},
 "entries":[
  {"session_id":"s2","performed_on":"2026-12-08",
   "warmup_sets":[{"id":"w1","set_number":1,"reps":5,"weight_kg":100,$SET}],
   "sets":[{"id":"a","set_number":1,"reps":6,"weight_kg":80,$SET},{"id":"b","set_number":2,"reps":3,"weight_kg":82.5,$SET}],
   "e1rm":{"e1rm_kg":92,"set_number":1,"reps":6,"weight_kg":80}},
  {"session_id":"s1","performed_on":"2026-11-30","warmup_sets":[],
   "sets":[{"id":"c","set_number":1,"reps":5,"weight_kg":80,$SET}],"e1rm":null}
 ]}
"""

internal const val MUSCLE_WEEKS_JSON = """
{"weeks":[
 {"week_start":"2026-11-23","week_end":"2026-11-29","unassigned_sets":0,
  "muscles":[{"muscle":"chest","sets":8,"direct_sets":8,"tonnage_kg":3000}]},
 {"week_start":"2026-11-30","week_end":"2026-12-06","unassigned_sets":0,
  "muscles":[{"muscle":"triceps","sets":3,"direct_sets":0,"tonnage_kg":0}]},
 {"week_start":"2026-12-07","week_end":"2026-12-13","unassigned_sets":1,
  "muscles":[{"muscle":"chest","sets":12.5,"direct_sets":10,"tonnage_kg":4200},
             {"muscle":"triceps","sets":4.5,"direct_sets":1,"tonnage_kg":300}]}
],"summary":[
 {"muscle":"chest","current_sets":12.5,"average_sets":4.0,"weeks_averaged":2},
 {"muscle":"triceps","current_sets":4.5,"average_sets":1.5,"weeks_averaged":2}
]}
"""
