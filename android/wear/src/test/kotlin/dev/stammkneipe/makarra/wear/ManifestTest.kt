package dev.stammkneipe.makarra.wear

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Issue #169 acceptance on the manifest: health foreground service, and none of the forbidden surface. */
class ManifestTest {
    private val manifest = File("src/main/AndroidManifest.xml").readText()
    private val build = File("build.gradle.kts").readText()

    @Test
    fun theServiceIsHealthTyped() {
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_HEALTH"))
        assertTrue(manifest.contains("android:foregroundServiceType=\"health\""))
        assertTrue(manifest.contains("android.permission.health.READ_HEART_RATE"))
    }

    /** #170: one tile provider, system-only, plus the week listener that refreshes it. */
    @Test
    fun theTileServiceIsDeclaredForTheSystemOnly() {
        assertTrue(manifest.contains(".tile.MakarraTileService"))
        assertTrue(manifest.contains("com.google.android.wearable.permission.BIND_TILE_PROVIDER"))
        assertTrue(manifest.contains("androidx.wear.tiles.action.BIND_TILE_PROVIDER"))
        assertTrue(manifest.contains(".WatchWeekListenerService"))
        assertTrue(manifest.contains("android:pathPrefix=\"/makarra/week\""))
    }

    @Test
    fun noLocationTokenOrNetworkStackOnTheWatch() {
        assertFalse(manifest.contains("ACCESS_FINE_LOCATION"))
        assertFalse(manifest.contains("ACCESS_COARSE_LOCATION"))
        assertFalse(build.contains("okhttp"))
        assertFalse(build.contains("connect-client"))
        assertFalse(build.contains("INTERNET"))
    }
}
