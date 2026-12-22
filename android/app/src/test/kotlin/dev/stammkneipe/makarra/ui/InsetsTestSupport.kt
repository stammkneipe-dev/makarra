package dev.stammkneipe.makarra.ui

import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Applies synthetic system-bar and IME insets to the Compose root of a Robolectric Compose test. */
internal fun <A : ComponentActivity> AndroidComposeTestRule<*, A>.dispatchInsets(
    statusPx: Int = 0,
    navigationPx: Int = 0,
    imePx: Int = 0,
) {
    val root = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
    val builder = WindowInsetsCompat.Builder()
    builder
        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusPx, 0, 0))
        .setVisible(WindowInsetsCompat.Type.statusBars(), statusPx > 0)
        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navigationPx))
        .setVisible(WindowInsetsCompat.Type.navigationBars(), navigationPx > 0)
        .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imePx))
        .setVisible(WindowInsetsCompat.Type.ime(), imePx > 0)
    val insets = builder.build()
    runOnUiThread { ViewCompat.dispatchApplyWindowInsets(root, insets) }
    waitForIdle()
}
