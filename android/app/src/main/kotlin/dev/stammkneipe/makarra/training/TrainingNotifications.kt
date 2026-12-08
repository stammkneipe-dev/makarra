package dev.stammkneipe.makarra.training

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import dev.stammkneipe.makarra.MakarraActivity
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.WorkoutDraft

/**
 * The two notifications of a workout (PLAN.md section 7): the ongoing one of [WorkoutService], silent, with
 * the rest countdown as a chronometer; and the rest-end cue, which carries the sound.
 */
object TrainingNotifications {
    const val ONGOING_ID = 10
    const val CUE_ID = 11
    const val WORKOUT_CHANNEL = "workout"
    const val REST_END_CHANNEL = "rest_end"

    fun ensureChannels(context: Context) {
        val manager = manager(context)
        manager.createNotificationChannel(
            NotificationChannel(
                WORKOUT_CHANNEL,
                context.getString(R.string.training_channel_workout),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val sound =
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        manager.createNotificationChannel(
            NotificationChannel(
                REST_END_CHANNEL,
                context.getString(R.string.training_channel_rest_end),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), sound) },
        )
    }

    /** Ongoing, not dismissible. While a rest runs it counts down to `endsAt`; tapping opens the workout. */
    fun ongoing(
        context: Context,
        draft: WorkoutDraft?,
    ): Notification {
        val builder =
            Notification
                .Builder(context, WORKOUT_CHANNEL)
                .setSmallIcon(R.drawable.ic_workout)
                .setContentTitle(draft?.title ?: context.getString(R.string.training_notification_title))
                .setContentIntent(openWorkout(context))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_WORKOUT)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        when (val rest = draft?.rest) {
            is RestState.Running ->
                builder
                    .setContentText(context.getString(R.string.training_notification_rest))
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setWhen(rest.endsAt.toEpochMilli())
            RestState.Idle, null ->
                builder
                    .setContentText(context.getString(R.string.training_notification_running))
                    .setShowWhen(false)
        }
        return builder.build()
    }

    /** The rest-end cue with the channel's sound. Replaces the previous cue. */
    fun postCue(context: Context) {
        ensureChannels(context)
        val cue =
            Notification
                .Builder(context, REST_END_CHANNEL)
                .setSmallIcon(R.drawable.ic_workout)
                .setContentTitle(context.getString(R.string.training_notification_rest_end))
                .setContentIntent(openWorkout(context))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .build()
        manager(context).notify(CUE_ID, cue)
    }

    fun clearCue(context: Context) = manager(context).cancel(CUE_ID)

    private fun openWorkout(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MakarraActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun manager(context: Context): NotificationManager =
        checkNotNull(context.getSystemService(NotificationManager::class.java)) { "no NotificationManager" }
}
