package dev.stammkneipe.makarra.ui.settings

import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.ui.stats.assertKeysShip
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #165: Sunday 18:00 Europe/Berlin, the offline decision, the inexact alarm, and the strings. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de")
class ReminderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun nextSundayIsEighteenBerlinTime() {
        // Wednesday 2026-12-09 in winter: CET, UTC+1.
        assertEquals(Instant.parse("2026-12-13T17:00:00Z"), nextSundayEvening(Instant.parse("2026-12-09T10:00:00Z")))
        // Sunday before 18:00 is today; at 18:00 it is next week.
        assertEquals(Instant.parse("2026-12-13T17:00:00Z"), nextSundayEvening(Instant.parse("2026-12-13T16:59:00Z")))
        assertEquals(Instant.parse("2026-12-20T17:00:00Z"), nextSundayEvening(Instant.parse("2026-12-13T17:00:00Z")))
        // Summer: CEST, UTC+2.
        assertEquals(Instant.parse("2026-07-05T16:00:00Z"), nextSundayEvening(Instant.parse("2026-07-01T08:00:00Z")))
    }

    @Test
    fun remindsWhenTheTargetIsOpenOrUnknown() {
        val sunday = LocalDate.parse("2026-12-13")
        val week = CalendarDate("2026-12-07")
        assertTrue(shouldRemind(ReminderSnapshot(week, 2, 3, null), sunday))
        assertFalse(shouldRemind(ReminderSnapshot(week, 3, 3, null), sunday))
        // The profile target wins over the week's.
        assertTrue(shouldRemind(ReminderSnapshot(week, 3, 3, 4), sunday))
        // A stored week from before, or none at all: the device cannot know, so it notifies.
        assertTrue(shouldRemind(ReminderSnapshot(CalendarDate("2026-11-30"), 9, 3, 3), sunday))
        assertTrue(shouldRemind(ReminderSnapshot(null, null, null, 3), sunday))
    }

    @Test
    fun theSwitchSchedulesAnInexactAlarmAndCancelsIt() {
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        val scheduler = ReminderScheduler(context) { Instant.parse("2026-12-09T10:00:00Z") }

        scheduler.scheduleSunday(true)
        val alarm = assertNotNull(alarms.nextScheduledAlarm)
        assertEquals(Instant.parse("2026-12-13T17:00:00Z").toEpochMilli(), alarm.triggerAtMs)
        assertTrue(alarm.isAllowWhileIdle)

        scheduler.scheduleSunday(false)
        assertNull(alarms.nextScheduledAlarm)
    }

    @Test
    fun theReceiversAreNotExported() {
        listOf(ReminderReceiver::class.java, ReminderBootReceiver::class.java).forEach {
            val info = context.packageManager.getReceiverInfo(ComponentName(context, it), PackageManager.GET_META_DATA)
            assertFalse(info.exported, it.simpleName)
        }
    }

    @Test
    fun theNotificationTextIsTheGermanString() {
        assertEquals("Kraftziel diese Woche prüfen", context.getString(R.string.settings_reminder_text))
    }

    @Test
    fun everySettingsKeyShipsInAllThreeLanguages() = assertKeysShip("settings_")
}
