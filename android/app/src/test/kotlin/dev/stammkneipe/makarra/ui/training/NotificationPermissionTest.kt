package dev.stammkneipe.makarra.ui.training

import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationPermissionTest {
    private val notifications = "android.permission.POST_NOTIFICATIONS"

    @Test
    fun lookupFailureKeepsAskingForThePermission() {
        assertTrue(notificationPermissionDeclared { error("package manager unavailable") })
    }

    @Test
    fun missingPermissionListKeepsAskingForThePermission() {
        assertTrue(notificationPermissionDeclared { null })
    }

    @Test
    fun declaredPermissionAsks() {
        assertTrue(notificationPermissionDeclared { listOf(notifications) })
    }

    @Test
    fun undeclaredPermissionSkipsTheRequest() {
        assertFalse(notificationPermissionDeclared { emptyList() })
    }

    @Test
    fun otherPermissionsDoNotCountAsDeclared() {
        assertFalse(notificationPermissionDeclared { listOf("android.permission.INTERNET") })
    }

    @Test
    fun helperTreatsUnknownListAsDeclared() {
        assertTrue(hasDeclaredNotificationPermission(null))
        assertTrue(hasDeclaredNotificationPermission(listOf(notifications)))
        assertFalse(hasDeclaredNotificationPermission(emptyList()))
    }
}
