package dev.stammkneipe.makarra.ui.settings

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.stammkneipe.makarra.MakarraActivity
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.WeeksResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

private val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
private const val REMINDER_HOUR = 18
private val REMINDER_TIME: LocalTime = LocalTime.of(REMINDER_HOUR, 0)

/** The next Sunday 18:00 Europe/Berlin strictly after [now] (#165). */
fun nextSundayEvening(now: Instant): Instant {
    val local = now.atZone(BERLIN)
    val sunday = local.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
    val candidate = sunday.atTime(REMINDER_TIME).atZone(BERLIN)
    return (if (candidate.isAfter(local)) candidate else candidate.plusWeeks(1)).toInstant()
}

/** What the device last heard from the server, kept so the reminder decides offline. */
data class ReminderSnapshot(
    val weekStart: CalendarDate?,
    val strengthSessions: Int?,
    val weekTarget: Int?,
    val profileTarget: Int?,
)

/**
 * Whether the Sunday reminder fires. No week for [today]'s ISO week means the device cannot know, so it
 * notifies. The profile target wins over the target of the stored week; the counts are the server's.
 */
fun shouldRemind(
    snapshot: ReminderSnapshot,
    today: LocalDate,
): Boolean {
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val sessions = snapshot.strengthSessions
    val target = snapshot.profileTarget ?: snapshot.weekTarget
    if (snapshot.weekStart?.iso != monday.toString() || sessions == null || target == null) return true
    return sessions < target
}

/** The Sunday reminder as the settings screen sees it. */
interface WeeklyReminder {
    suspend fun enabled(): Boolean

    /** Stores the switch and schedules or cancels the alarm. */
    suspend fun setEnabled(on: Boolean)

    suspend fun rememberTarget(target: Int)

    suspend fun rememberWeeks(weeks: WeeksResponse)
}

/**
 * One inexact alarm, `setAndAllowWhileIdle` (#165: no exact alarms, no WorkManager). The receiver posts
 * the notification and schedules the following Sunday.
 */
class ReminderScheduler(
    private val context: Context,
    private val clock: () -> Instant = Instant::now,
) {
    private val alarms: AlarmManager = checkNotNull(context.getSystemService(AlarmManager::class.java))

    fun scheduleSunday(enabled: Boolean) {
        if (enabled) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextSundayEvening(clock()).toEpochMilli(), pending())
        } else {
            alarms.cancel(pending())
        }
    }

    private fun pending(): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, ReminderReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private companion object {
        const val REQUEST_CODE = 2
    }
}

/** [WeeklyReminder] in a private `SharedPreferences` file; like the training prefs it outlives sign-out. */
class SystemWeeklyReminder(
    context: Context,
    private val scheduler: ReminderScheduler = ReminderScheduler(context.applicationContext),
) : WeeklyReminder {
    private val store = ReminderStore(context.applicationContext)

    override suspend fun enabled(): Boolean = withContext(Dispatchers.IO) { store.enabled() }

    override suspend fun setEnabled(on: Boolean) {
        withContext(Dispatchers.IO) { store.setEnabled(on) }
        scheduler.scheduleSunday(on)
    }

    override suspend fun rememberTarget(target: Int) = withContext(Dispatchers.IO) { store.saveTarget(target) }

    override suspend fun rememberWeeks(weeks: WeeksResponse) = withContext(Dispatchers.IO) { store.saveWeeks(weeks) }
}

internal class ReminderStore(
    context: Context,
) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun enabled(): Boolean = prefs.getBoolean(ENABLED, false)

    fun setEnabled(on: Boolean) = prefs.edit().putBoolean(ENABLED, on).apply()

    fun saveTarget(target: Int) = prefs.edit().putInt(PROFILE_TARGET, target).apply()

    /** The current week is the last one the server sends. */
    fun saveWeeks(weeks: WeeksResponse) {
        val current = weeks.weeks.lastOrNull() ?: return
        prefs
            .edit()
            .putString(WEEK_START, current.weekStart.iso)
            .putInt(STRENGTH, current.strengthSessions)
            .putInt(WEEK_TARGET, weeks.target)
            .apply()
    }

    fun snapshot() =
        ReminderSnapshot(
            weekStart = prefs.getString(WEEK_START, null)?.let(::CalendarDate),
            strengthSessions = intOrNull(STRENGTH),
            weekTarget = intOrNull(WEEK_TARGET),
            profileTarget = intOrNull(PROFILE_TARGET),
        )

    private fun intOrNull(key: String): Int? = if (prefs.contains(key)) prefs.getInt(key, 0) else null

    private companion object {
        const val FILE = "reminder"
        const val ENABLED = "enabled"
        const val WEEK_START = "weekStart"
        const val STRENGTH = "strengthSessions"
        const val WEEK_TARGET = "weekTarget"
        const val PROFILE_TARGET = "profileTarget"
    }
}

/** Sunday 18:00: notify when the target is open (or unknown), then schedule the next Sunday. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val store = ReminderStore(context.applicationContext)
        if (!store.enabled()) return
        if (shouldRemind(store.snapshot(), LocalDate.now(BERLIN))) ReminderNotification.post(context)
        ReminderScheduler(context.applicationContext).scheduleSunday(true)
    }
}

/** Alarms do not survive a reboot; a switched-on reminder is scheduled again. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (ReminderStore(context.applicationContext).enabled()) {
            ReminderScheduler(context.applicationContext).scheduleSunday(true)
        }
    }
}

object ReminderNotification {
    const val ID = 12
    const val CHANNEL = "weekly_reminder"

    fun post(context: Context) {
        val manager = checkNotNull(context.getSystemService(NotificationManager::class.java))
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.settings_reminder_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MakarraActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_workout)
                .setContentTitle(context.getString(R.string.settings_reminder_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .build()
        manager.notify(ID, notification)
    }
}
