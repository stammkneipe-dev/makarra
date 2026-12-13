package dev.stammkneipe.makarra.wear

import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The health foreground service of the watch workout (issue #169, ADR-021). It drives the shared
 * [WearWorkoutController] from the snapshot flow, the recorder's heart rate, and a one-second tick,
 * and carries the ongoing notification (static and animated icons, tap back to the workout). When
 * the exercise ends — saved, discarded, or ended by the platform — it clears the ongoing activity
 * and stops; the next open of the watch app starts it again.
 */
class WorkoutService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controller by lazy { WearSessionStore.controller(this) }
    private var collecting = false
    private var promotedTitle: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        ensureChannels()
        // Android requires startForeground soon after startForegroundService, before any suspend work.
        if (!promote(currentTitle())) return START_NOT_STICKY
        if (!collecting) {
            collecting = true
            collectAll()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun collectAll() {
        scope.launch {
            WatchContextStore.contextFlow.collect { context ->
                if (context != null) quietly { controller.onContext(context) }
            }
        }
        scope.launch {
            controller.recorder.heartRate.collect { bpm -> quietly { controller.onHeartRate(bpm) } }
        }
        scope.launch {
            controller.recorder.abnormalEnd.collect { reason -> controller.onAbnormalEnd(reason) }
        }
        scope.launch {
            while (true) {
                delay(TICK_MILLIS)
                quietly { controller.tick() }
            }
        }
        scope.launch {
            controller.uiState.collect { state ->
                when (state) {
                    is WearUiState.Recording -> promote(state.snapshot.title)
                    WearUiState.EndedSaved,
                    WearUiState.EndedDiscarded,
                    WearUiState.StaleEnded,
                    is WearUiState.EndedAbnormally,
                    -> {
                        promotedTitle = null
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                    WearUiState.Idle -> Unit
                }
            }
        }
    }

    /** A collector failure (Data Layer down) loses that wake-up only; the next event carries on. */
    private suspend fun quietly(step: suspend () -> Unit) {
        try {
            step()
        } catch (failure: CancellationException) {
            throw failure
        } catch (ignored: Exception) {
            // The binding and the draft survive a missed wake-up; the next snapshot rebinds.
        }
    }

    private fun currentTitle(): String =
        when (val state = controller.uiState.value) {
            is WearUiState.Recording -> state.snapshot.title
            else -> getString(R.string.app_name)
        }

    private fun promote(title: String): Boolean {
        if (title == promotedTitle && controller.uiState.value is WearUiState.Recording) return true
        promotedTitle = title
        val builder = ongoingBuilder(title)
        val ongoing =
            OngoingActivity
                .Builder(this, NOTIFICATION_ID, builder)
                .setAnimatedIcon(R.drawable.ic_workout_animated)
                .setStaticIcon(R.drawable.ic_workout_static)
                .setTouchIntent(contentIntent())
                .build()
        ongoing.apply(this)
        return try {
            startForeground(
                NOTIFICATION_ID,
                builder.build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH,
            )
            true
        } catch (ignored: ForegroundServiceStartNotAllowedException) {
            stopSelf()
            false
        }
    }

    private fun ongoingBuilder(title: String): NotificationCompat.Builder =
        NotificationCompat
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_workout_static)
            .setContentTitle(title)
            .setContentText(getString(R.string.wear_ongoing_text))
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(contentIntent())

    private fun contentIntent(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, WatchActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun ensureChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.wear_ongoing_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    companion object {
        const val CHANNEL_ID = "wear-workout"
        const val ENDED_CHANNEL_ID = "wear-workout-ended"
        const val NOTIFICATION_ID = 1
        const val ENDED_NOTIFICATION_ID = 2
        private const val TICK_MILLIS = 1000L

        /** Starts the service if needed; it binds as soon as the phone's snapshot asks it to. */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, WorkoutService::class.java),
                )
            } catch (ignored: ForegroundServiceStartNotAllowedException) {
                // From the background; the next open of the watch app starts it.
            }
        }
    }
}
