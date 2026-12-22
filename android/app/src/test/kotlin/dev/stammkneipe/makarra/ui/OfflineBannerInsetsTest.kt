package dev.stammkneipe.makarra.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.stammkneipe.makarra.MakarraRoot
import dev.stammkneipe.makarra.ShellOptions
import dev.stammkneipe.makarra.auth.SessionState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

/** The offline banner owns the status-bar inset; the header under it must not add the inset again. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class OfflineBannerInsetsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun shellHeaderBelowTheOfflineBannerGetsNoExtraStatusBarPadding() {
        val screen =
            TabContent(
                start = {
                    Box(Modifier.fillMaxSize()) {
                        Text("Inhalt", Modifier.statusBarsPadding())
                    }
                },
            )
        compose.setContent {
            MakarraTheme {
                MakarraRoot(
                    state = SessionState.Offline,
                    onBrowser = {},
                    onPaste = {},
                    shell = ShellOptions(screens = mapOf(AppDestination.Today to screen)),
                )
            }
        }
        val density = compose.activity.resources.displayMetrics.density
        compose.dispatchInsets(statusPx = (24 * density).toInt(), navigationPx = (24 * density).toInt())

        val banner = compose.onNodeWithText("Offline. Die App zeigt den letzten Stand.").fetchSemanticsNode()
        val header = compose.onNodeWithText("Inhalt").fetchSemanticsNode()
        // Only the banner's own 8dp bottom padding may sit between its text and the header.
        val extra = header.boundsInRoot.top - banner.boundsInRoot.bottom
        assertTrue(
            extra <= 8f * density + 1f,
            "header below offline banner adds $extra px of status-bar padding",
        )
    }
}
