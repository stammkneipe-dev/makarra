package dev.stammkneipe.makarra.ui.progress

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.rememberNavController
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.PhoneTabs
import dev.stammkneipe.makarra.ui.dispatchInsets
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.tracking.Harness
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The weight form's scroll viewport ends directly above the IME; the save button stays reachable. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class FormImeInsetsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val h = Harness()

    @Before
    fun content() {
        h.api.bodyweightReply = { emptyList() }
        h.api.trendReply = {
            TrendResponse(CalendarDate("2026-06-09"), CalendarDate("2026-12-08"), emptyList(), null, 0.0, 0.0, 0.0)
        }
        val deps =
            ProgressDeps(
                stats = StatsDeps(h.api, onUnauthorized = {}),
                tracking = h.deps,
                measurements = h.measurements,
            )
        compose.setContent {
            MakarraTheme {
                PhoneTabs(
                    minimize = false,
                    host = { modifier ->
                        Box(modifier) {
                            ProgressRoot(
                                nav = rememberNavController(),
                                initial = ProgressSection.Body,
                                deps = deps,
                            )
                        }
                    },
                    tabs = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = true,
                                onClick = {},
                                icon = {},
                                label = { Text("Heute") },
                            )
                        }
                    },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Eintragen").performClick()
        compose.waitForIdle()
    }

    @Test
    fun formViewportEndsDirectlyAboveTheIme() {
        val density = compose.activity.resources.displayMetrics.density
        val imePx = (280 * density).toInt()
        compose.dispatchInsets(statusPx = (24 * density).toInt(), navigationPx = (24 * density).toInt(), imePx = imePx)

        val save = compose.onNodeWithText("Sichern")
        save.performScrollTo()
        save.assertIsDisplayed()
        val rootHeight =
            compose
                .onRoot()
                .fetchSemanticsNode()
                .boundsInRoot.height
        val viewportBottom =
            compose
                .onAllNodes(hasScrollAction())
                .fetchSemanticsNodes()
                .maxOf { it.boundsInRoot.bottom }
        val gap = rootHeight - imePx - viewportBottom
        assertTrue(gap >= -1f, "form overlaps IME: gap=$gap")
        assertEquals(0f, gap, 1f, "form viewport wastes $gap px above the IME")
    }
}
