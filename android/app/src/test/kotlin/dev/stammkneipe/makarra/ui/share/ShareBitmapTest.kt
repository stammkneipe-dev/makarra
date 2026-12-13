package dev.stammkneipe.makarra.ui.share

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.stats.assertKeysShip
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertTrue

/** #172 acceptance: a real bitmap, no ring for a null week, and no external asset call. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de")
class ShareBitmapTest {
    @get:Rule
    val compose = createComposeRule()

    private val week =
        WeekStat(
            weekStart = CalendarDate("2026-12-07"),
            weekEnd = CalendarDate("2026-12-13"),
            strengthSessions = 2,
            bikeSessions = 0,
            swimSessions = 0,
            metTarget = false,
        )

    private fun session(exercises: List<SessionExercise> = listOf(bench())) =
        StrengthSession(
            id = "s1",
            clientRequestId = "app-1",
            performedOn = CalendarDate("2026-12-09"),
            notes = null,
            exercises = exercises,
            createdAt = "2026-12-09T18:00:00Z",
            updatedAt = "2026-12-09T18:00:00Z",
        )

    private fun bench() =
        SessionExercise(
            id = "e1",
            exerciseId = "bench",
            exerciseName = "Bench Press",
            exerciseNameDe = "Bankdrücken",
            exerciseDisplayName = "Bankdrücken",
            position = 0,
            notes = null,
            superset = null,
            warmupSets = emptyList(),
            sets = emptyList(),
        )

    @Test
    fun oneExerciseSessionRendersABitmapWiderThanZero() {
        val bitmap = shareBitmap(session(), week)

        assertTrue(bitmap.width > 0, "width=${bitmap.width}")
        assertTrue(bitmap.height > 0, "height=${bitmap.height}")
    }

    @Test
    fun emptySessionRendersTitleAndDateOnly() {
        val bitmap = shareBitmap(session(emptyList()), week = null)

        assertTrue(bitmap.width > 0)
        compose.setContent { MakarraTheme { ShareCardPreview(session(emptyList()), week = null) } }
        compose.onNodeWithText("Mittwoch, 9. Dezember 2026").assertExists()
        compose.onAllNodesWithText("Bankdrücken").assertCountEquals(0)
    }

    @Test
    fun aNullWeekOmitsTheRingAndNeverShowsZeroOfZero() {
        compose.setContent { MakarraTheme { ShareCardPreview(session(), week = null) } }

        compose.onNodeWithText("Bankdrücken").assertExists()
        compose.onAllNodesWithText("0/0").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("2× Kraft diese Woche").assertCountEquals(0)
    }

    @Test
    fun aWeekShowsItsCountInTheRing() {
        val bitmap = shareBitmap(session(), week)
        assertTrue(bitmap.width > 0)

        compose.setContent { MakarraTheme { ShareCardPreview(session(), week) } }
        compose.onNodeWithText("2").assertExists()
        compose.onNodeWithContentDescription("2× Kraft diese Woche").assertExists()
    }

    @Test
    fun noExternalAssetIsCalledFromTheNewFiles() {
        val folder = File("src/main/kotlin/dev/stammkneipe/makarra/ui/share")
        val sources = folder.listFiles().orEmpty()
        assertTrue(sources.isNotEmpty())
        sources.forEach { file ->
            val text = file.readText().lowercase()
            assertTrue("entitlement" !in text, file.name)
            assertTrue("assets/gold" !in text, file.name)
            assertTrue("http://" !in text && "https://" !in text, file.name)
        }
    }

    @Test
    fun everyShareKeyShipsInAllThreeLanguages() = assertKeysShip("share_")
}
