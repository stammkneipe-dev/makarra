package dev.stammkneipe.makarra.training

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.RingtoneManager
import android.os.IBinder
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.data.RoomDraftStore
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.WorkoutDraft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant

/**
 * The health foreground service of a workout in progress (issue #156, PLAN.md section 7). It owns no copy
 * of the draft: every start reads [DraftStore] and redraws the ongoing notification. No draft: it stops.
 * Sticky, so after process death it comes back, finds the draft, and keeps counting; without a draft the
 * restart stops itself. While alive at the cue it plays the sound once and cancels the alarm.
 */
class WorkoutService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()
    private var cueJob: Job? = null
    private var ownDatabase: MakarraDatabase? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        TrainingNotifications.ensureChannels(this)
        // Android requires startForeground soon after startForegroundService, before the draft is read.
        if (!promote(null)) return START_NOT_STICKY
        scope.launch { lock.withLock { redraw() } }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        ownDatabase?.close()
        super.onDestroy()
    }

    private suspend fun redraw() {
        val draft = load()
        if (draft == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        promote(draft)
        // The exact alarm follows cueAt (null for a watch-recorded workout); this in-process watch
        // exists so the phone gong can still sound while the live screen is resumed (#214).
        watchCue(RestAlarm.cueAtAnyRecorder(draft), draft)
    }

    /** False when Android refuses a foreground start, e.g. a sticky restart from the background. */
    private fun promote(draft: WorkoutDraft?): Boolean =
        try {
            startForeground(
                TrainingNotifications.ONGOING_ID,
                TrainingNotifications.ongoing(this, draft),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH,
            )
            true
        } catch (ignored: ForegroundServiceStartNotAllowedException) {
            // The draft stays in Room and the alarm still fires; the next app start shows the workout again.
            stopSelf()
            false
        }

    private fun watchCue(
        at: Instant?,
        draft: WorkoutDraft,
    ) {
        cueJob?.cancel()
        if (at == null) return
        cueJob =
            scope.launch {
                delay(Duration.between(Instant.now(), at).toMillis().coerceAtLeast(0))
                RestAlarm(this@WorkoutService).cancel()
                val mayPlay =
                    RestAlarm.shouldPlayPhoneCue(draft, LiveScreenResumed.isResumed())
                if (RestCue.claim(at.toEpochMilli()) && mayPlay) {
                    playOnce()
                }
                lock.withLock { redraw() }
            }
    }

    private fun playOnce() {
        RingtoneManager
            .getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            ?.play()
    }

    /** The store the app registered, or the database file when the service runs without the app's graph. */
    private suspend fun load(): WorkoutDraft? {
        val store =
            WorkoutStore.current ?: RoomDraftStore(
                ownDatabase ?: MakarraDatabase.open(applicationContext).also { ownDatabase = it },
            )
        return try {
            store.load()
        } catch (ignored: IllegalStateException) {
            // A draft this version cannot read is no workout to show; the app decides what to do with it.
            null
        }
    }

    /** [ServiceControl] for the app. */
    class Control(
        context: Context,
    ) : ServiceControl {
        private val context = context.applicationContext

        override fun refresh() {
            try {
                context.startForegroundService(Intent(context, WorkoutService::class.java))
            } catch (ignored: ForegroundServiceStartNotAllowedException) {
                // Called from the background, e.g. a finish after the app left the screen; nothing to show.
            }
        }

        override fun stop() {
            context.stopService(Intent(context, WorkoutService::class.java))
        }
    }
}

/**
 * The [DraftStore] of the running app graph, so the service reads the same database instance as the
 * screens (and the in-memory one in device tests). Null when the process was restarted for the service.
 */
object WorkoutStore {
    @Volatile
    var current: DraftStore? = null
}
