package dev.stammkneipe.makarra

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.demo.DemoActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

/**
 * Store-screenshot capture (docs/android/screenshots.md). Launches the debug-only
 * [DemoActivity] with the `scene`/`dark` instrumentation arguments, asserts the
 * scene's headline string is on screen, and writes a native-resolution PNG to the
 * app's external files dir (`store_screenshots/<scene>-<dark|light>.png`), where
 * `android/scripts/store_screenshots.py` pulls it. Debug variant only: release
 * builds contain neither this test nor `DemoActivity` (both live outside `src/main`).
 */
class StoreScreenshotTest {
    private val arguments = InstrumentationRegistry.getArguments()
    private val scene = arguments.getString(ARG_SCENE) ?: DemoActivity.SCENE_OVERVIEW
    private val dark = arguments.getString(ARG_DARK) == "true"
    private val outName = arguments.getString(ARG_OUT) ?: "$scene-${if (dark) "dark" else "light"}.png"

    private val activityRef =
        java.util.concurrent.atomic
            .AtomicReference<DemoActivity?>()

    @get:Rule
    val compose =
        AndroidComposeTestRule<ActivityScenarioRule<DemoActivity>, DemoActivity>(
            ActivityScenarioRule<DemoActivity>(
                Intent(InstrumentationRegistry.getInstrumentation().targetContext, DemoActivity::class.java)
                    .putExtra(DemoActivity.EXTRA_SCENE, scene)
                    .putExtra(DemoActivity.EXTRA_DARK, dark),
            ),
        ) { rule ->
            rule.scenario.onActivity { activityRef.set(it) }
            activityRef.get() ?: error("DemoActivity did not launch")
        }

    @Test
    fun captureScene() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val expected =
            when (scene) {
                DemoActivity.SCENE_LIVE -> context.getString(R.string.training_rest_skip)
                DemoActivity.SCENE_STATS -> context.getString(R.string.stats_title)
                DemoActivity.SCENE_HEATMAP -> context.getString(R.string.stats_heatmap_title)
                DemoActivity.SCENE_BUILDER -> context.getString(R.string.session_builder_title)
                DemoActivity.SCENE_PLAN -> context.getString(R.string.planning_title)
                DemoActivity.SCENE_HISTORY -> context.getString(R.string.destination_history)
                DemoActivity.SCENE_SETTINGS -> context.getString(R.string.destination_settings)
                else -> context.getString(R.string.planning_today)
            }
        val node = compose.onNodeWithText(expected, substring = scene == DemoActivity.SCENE_LIVE)
        node.assertIsDisplayed()
        if (scene == DemoActivity.SCENE_STATS) {
            // The store card shows the lower half: progression, calculator, muscles, not the week
            // ring the overview already has.
            compose
                .onNode(hasScrollAction())
                .performScrollToNode(hasText(context.getString(R.string.stats_muscles_title)))
        }

        val dir = File(context.getExternalFilesDir(null), "store_screenshots")
        dir.mkdirs()
        val file = File(dir, outName)
        val bitmap: Bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        assertTrue("capture_to_image_wrote_${file.length() > 0}", file.length() > 0)
    }

    private companion object {
        const val ARG_SCENE = "scene"
        const val ARG_DARK = "dark"
        const val ARG_OUT = "out"
    }
}
