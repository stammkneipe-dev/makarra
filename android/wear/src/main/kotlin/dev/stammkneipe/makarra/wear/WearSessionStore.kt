package dev.stammkneipe.makarra.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.Instant

/**
 * The one watch session of this process (issue #169): the activity and the foreground service
 * share one [WearWorkoutController], so the binding, the series, and the vibration memory cannot
 * split between two owners. Created on first use with the application context.
 */
object WearSessionStore {
    @Volatile
    private var current: WearWorkoutController? = null

    private val lock = Any()

    fun controller(context: Context): WearWorkoutController =
        current ?: synchronized(lock) {
            current ?: create(context.applicationContext).also { current = it }
        }

    private fun create(appContext: Context): WearWorkoutController {
        ensureEndedChannel(appContext)
        return WearWorkoutController(
            recorder = ExerciseRecorder(appContext),
            side = WearWatchSideChannel(appContext),
            vibrator = RestVibrator { vibrateRestEnd(appContext) },
            notifier = ExerciseEndedNotifier { reason -> notifyEnded(appContext, reason) },
            clock = Instant::now,
        )
    }

    /** Two strong taps at a rest end, while the exercise runs (issue #169 step 9). */
    private fun vibrateRestEnd(context: Context) {
        val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        vibrator.vibrate(VibrationEffect.createWaveform(REST_END_PATTERN, -1))
    }

    /** The watch-side notice of an exercise the platform ended; the phone draft is untouched. */
    private fun notifyEnded(
        context: Context,
        reason: RecorderAbnormalEnd,
    ) {
        val text =
            context.getString(
                if (reason == RecorderAbnormalEnd.PermissionLost) {
                    R.string.wear_ended_permission_lost
                } else {
                    R.string.wear_ended_taken_over
                },
            )
        val intent =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, WatchActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat
                .Builder(context, WorkoutService.ENDED_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_workout_static)
                .setContentTitle(context.getString(R.string.wear_ended_title))
                .setContentText(text)
                .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                .setContentIntent(intent)
                .setAutoCancel(true)
                .build()
        try {
            NotificationManagerCompat.from(context).notify(WorkoutService.ENDED_NOTIFICATION_ID, notification)
        } catch (ignored: SecurityException) {
            // Notifications not granted; the ended screen still says why.
        }
    }

    private const val VIBRATE_ON_MILLIS = 200L
    private const val VIBRATE_PAUSE_MILLIS = 100L

    /** On-off-on: two taps. The leading zero is the wait before the first tap. */
    private val REST_END_PATTERN = longArrayOf(0L, VIBRATE_ON_MILLIS, VIBRATE_PAUSE_MILLIS, VIBRATE_ON_MILLIS)

    private fun ensureEndedChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(WorkoutService.ENDED_CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    WorkoutService.ENDED_CHANNEL_ID,
                    context.getString(R.string.wear_ended_channel),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }
}
