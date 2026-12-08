package dev.stammkneipe.makarra.training

import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Issue #156 acceptance: the merged manifest declares the health service and exact alarms, not USE_EXACT_ALARM. */
@RunWith(RobolectricTestRunner::class)
class ManifestTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun theWorkoutServiceIsOfTypeHealth() {
        val info = context.packageManager.getServiceInfo(ComponentName(context, WorkoutService::class.java), 0)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH, info.foregroundServiceType)
        assertFalse(info.exported)
    }

    @Test
    fun permissionsAreTheExactAlarmAndHealthServiceOnes() {
        val requested =
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions
                .orEmpty()
                .toSet()
        assertTrue("android.permission.SCHEDULE_EXACT_ALARM" in requested)
        assertTrue("android.permission.FOREGROUND_SERVICE" in requested)
        assertTrue("android.permission.FOREGROUND_SERVICE_HEALTH" in requested)
        assertFalse("android.permission.USE_EXACT_ALARM" in requested)
        assertFalse(requested.any { it.contains("LOCATION") }, requested.toString())
    }
}
