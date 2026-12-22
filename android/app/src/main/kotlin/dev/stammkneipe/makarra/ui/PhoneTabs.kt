package dev.stammkneipe.makarra.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll

private const val TAB_MOTION_MS = 200

/** Animate the measured inset, not an overlay: the workout controls follow the tabs down to the gesture area. */
@Composable
internal fun PhoneTabs(
    minimize: Boolean,
    showTabs: Boolean = true,
    host: @Composable (Modifier) -> Unit,
    tabs: @Composable () -> Unit,
) {
    var visible by remember(minimize) { mutableStateOf(true) }
    val scroll = remember(minimize) { tabScroll { visible = it } }
    val imeOpen = WindowInsets.isImeVisible
    Scaffold(
        // The tab roots draw their own top bars and the bar below handles the navigation inset;
        // a second system-bar inset here would push every screen down twice.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            // Profil is a detail page of no tab: no bar there, and back returns to the tab below it.
            // The keyboard replaces the tab bar; keeping it would reserve dead height above the IME.
            if (showTabs && !imeOpen) {
                Box(Modifier.navigationBarsPadding()) {
                    AnimatedVisibility(
                        visible = visible,
                        enter = expandVertically(tween(TAB_MOTION_MS), expandFrom = Alignment.Top),
                        exit = shrinkVertically(tween(TAB_MOTION_MS), shrinkTowards = Alignment.Top),
                    ) { tabs() }
                }
            }
        },
    ) { padding ->
        val content = Modifier.padding(padding).consumeWindowInsets(padding)
        host(if (minimize) content.nestedScroll(scroll) else content)
    }
}

/** Observe actual list movement. An upward return gesture can reveal tabs even if the shorter list now fits. */
private fun tabScroll(show: (Boolean) -> Unit) =
    object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            if (source == NestedScrollSource.UserInput) {
                if (consumed.y < 0f) show(false)
                if (consumed.y > 0f || available.y > 0f) show(true)
            }
            return Offset.Zero
        }
    }
