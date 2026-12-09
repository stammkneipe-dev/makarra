package dev.stammkneipe.makarra.health

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.ui.health.HealthRationaleActivity
import dev.stammkneipe.makarra.ui.stats.assertKeysShip
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** #166 acceptance: the merged manifest asks for exactly the ADR-022 types and routes both rationale intents. */
@RunWith(RobolectricTestRunner::class)
class HealthManifestTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val requested: Set<String> =
        context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions
            .orEmpty()
            .toSet()

    @Test
    fun theHealthPermissionsAreExactlyTheOnesTheAppRequests() {
        assertEquals(HealthPermissions.all, requested.filter { it.startsWith("android.permission.health.") }.toSet())
    }

    @Test
    fun noBackgroundReadNoHistoryReadNoStepsSleepOrLocation() {
        assertFalse("android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND" in requested)
        assertFalse("android.permission.health.READ_HEALTH_DATA_HISTORY" in requested)
        listOf("STEPS", "SLEEP", "LOCATION").forEach { word ->
            assertFalse(requested.any { it.contains(word) }, "$word in $requested")
        }
    }

    @Test
    fun bothRationaleIntentsOpenTheRationaleActivity() {
        val rationale = Intent("androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE").setPackage(context.packageName)
        val usage =
            Intent("android.intent.action.VIEW_PERMISSION_USAGE")
                .addCategory("android.intent.category.HEALTH_PERMISSIONS")
                .setPackage(context.packageName)
        listOf(rationale, usage).forEach { intent ->
            val found = context.packageManager.queryIntentActivities(intent, 0)
            assertTrue(found.isNotEmpty(), intent.action)
            val target = found.single().activityInfo
            assertTrue(target.exported, intent.action)
            assertTrue(
                target.name == HealthRationaleActivity::class.java.name ||
                    target.targetActivity == HealthRationaleActivity::class.java.name,
                target.name,
            )
        }
    }

    @Test
    fun everyHealthKeyShipsInAllThreeLanguages() = assertKeysShip("health_")
}
