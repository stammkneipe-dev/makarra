package dev.stammkneipe.makarra.ui.training

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * The rest countdown: it ticks to the end, shows the end once, and stays there. The end cue is the
 * tile's state (one colour change, no flashing), so later frames cannot trigger it again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class RestTileTest {
    @get:Rule
    val compose = createComposeRule()

    private val start = Instant.parse("2026-12-08T18:00:00Z")

    @Test
    fun countdownReachesTheEndOnceAndStaysThere() {
        var now = start
        val rest = RestState.Running(start.plusSeconds(3), 3)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MakarraTheme { RestTile(rest, onSkip = {}, modifier = Modifier, now = { now }) }
        }
        compose.onNodeWithText("0:03").assertExists()

        now = start.plusSeconds(1)
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("0:02").assertExists()

        now = start.plusSeconds(4)
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("Pause vorbei").assertExists()

        // The end is a state, not a repeated animation: later frames bring neither the countdown
        // back nor a second end.
        compose.mainClock.advanceTimeBy(2_000)
        compose.onAllNodesWithText("Pause vorbei").assertCountEquals(1)
        compose.onNodeWithText("0:01").assertDoesNotExist()
    }

    @Test
    fun skipIsStillOfferedAtTheEnd() {
        var now = start
        var skipped = false
        val rest = RestState.Running(start.plusSeconds(1), 1)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MakarraTheme { RestTile(rest, onSkip = { skipped = true }, modifier = Modifier, now = { now }) }
        }

        now = start.plusSeconds(2)
        compose.mainClock.advanceTimeBy(300)

        compose.onNodeWithText("Pause vorbei").assertExists()
        compose.onNodeWithContentDescription("Pause überspringen").performClick()
        assertTrue(skipped)
    }
}
