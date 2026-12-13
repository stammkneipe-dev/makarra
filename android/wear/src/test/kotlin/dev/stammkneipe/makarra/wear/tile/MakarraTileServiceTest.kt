package dev.stammkneipe.makarra.wear.tile

import android.content.ComponentName
import androidx.wear.protolayout.ActionBuilders
import dev.stammkneipe.makarra.wear.WatchActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** Issue #170 acceptance at the click: the whole tile launches the watch workout activity. */
@RunWith(RobolectricTestRunner::class)
class MakarraTileServiceTest {
    @Test
    fun tileClickLaunchesTheWatchActivity() {
        val target = ComponentName("dev.stammkneipe.makarra", WatchActivity::class.java.name)

        val launch = assertIs<ActionBuilders.LaunchAction>(tileClick(target).onClick)
        val activity = assertNotNull(launch.androidActivity)

        assertEquals("dev.stammkneipe.makarra", activity.packageName)
        assertEquals(WatchActivity::class.java.name, activity.className)
    }
}
