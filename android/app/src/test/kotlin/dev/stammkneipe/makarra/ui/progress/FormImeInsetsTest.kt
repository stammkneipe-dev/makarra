package dev.stammkneipe.makarra.ui.progress

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.rememberNavController
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.ui.Dash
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

/** The scroll viewport ends at the pinned save button, and its bottom padding ends at the IME. */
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
        compose.onNodeWithText("Wiegen").performClick()
        compose.waitForIdle()
    }

    @Test
    fun formViewportEndsDirectlyAboveTheIme() {
        val density = compose.activity.resources.displayMetrics.density
        val imePx = (280 * density).toInt()
        compose.dispatchInsets(statusPx = (24 * density).toInt(), navigationPx = (24 * density).toInt(), imePx = imePx)

        val save = compose.onNodeWithText("Sichern")
        save.assertIsDisplayed()
        val rootHeight =
            compose
                .onRoot()
                .fetchSemanticsNode()
                .boundsInRoot.height
        val viewport =
            compose
                .onAllNodes(hasScrollAction())
                .fetchSemanticsNodes()
                .maxBy { it.boundsInRoot.bottom }
                .boundsInRoot
        val saveBounds = save.fetchSemanticsNode().boundsInRoot
        assertEquals(saveBounds.top, viewport.bottom, 1f, "form fields must scroll up to the pinned button")
        val viewportBottom = saveBounds.bottom + Dash.gap.value * density
        val gap = rootHeight - imePx - viewportBottom
        assertTrue(gap >= -1f, "form overlaps IME: gap=$gap")
        assertEquals(0f, gap, 1f, "form viewport wastes $gap px above the IME")

        val fields = compose.onAllNodes(hasSetTextAction())
        val lastField = fields[fields.fetchSemanticsNodes().lastIndex]
        lastField.performScrollTo()
        compose.waitForIdle()
        save.assertIsDisplayed()
        lastField.assertIsDisplayed()
        val fieldBounds = lastField.fetchSemanticsNode().boundsInRoot
        assertTrue(
            fieldBounds.top >= viewport.top - 1f,
            "field scrolls above the form viewport: ${fieldBounds.top} < ${viewport.top}",
        )
        assertTrue(
            fieldBounds.bottom <= viewport.bottom + 1f,
            "field hides behind the pinned button: ${fieldBounds.bottom} > ${viewport.bottom}",
        )
        assertTrue(
            fieldBounds.bottom <= rootHeight - imePx + 1f,
            "field overlaps IME: ${fieldBounds.bottom} > ${rootHeight - imePx}",
        )
    }
}
