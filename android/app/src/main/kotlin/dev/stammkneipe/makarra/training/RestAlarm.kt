package dev.stammkneipe.makarra.training

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.WorkoutDraft
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

/** The part of `AlarmManager` the rest alarm uses, so tests record timestamps instead of a device clock. */
interface AlarmScheduler {
    fun schedule(
        id: Int,
        atMillis: Long,
    )

    fun cancel(id: Int)
}

/**
 * The rest-end sound when the process may be gone (issue #156, PLAN.md section 7): one alarm, id
 * [ALARM_ID], so a new rest or stopwatch cue replaces the previous one.
 */
class RestAlarm(
    private val scheduler: AlarmScheduler,
) {
    constructor(context: Context) : this(SystemAlarmScheduler(context.applicationContext))

    fun schedule(endsAt: Instant) = scheduler.schedule(ALARM_ID, endsAt.toEpochMilli())

    fun cancel() = scheduler.cancel(ALARM_ID)

    companion object {
        const val ALARM_ID = 1

        /**
         * When the phone should sound for [draft]: the end of a running rest, else the target of a running
         * stopwatch (issue #157). Null while the watch records: the watch vibrates instead, and no exact
         * alarm is scheduled (issue #214).
         */
        fun cueAt(draft: WorkoutDraft): Instant? {
            if (draft.recorder == HealthRecorder.Watch) return null
            return cueAtAnyRecorder(draft)
        }

        /** The cue instant regardless of who records; the foreground service watches it for the gong rule. */
        fun cueAtAnyRecorder(draft: WorkoutDraft): Instant? =
            when (val rest = draft.rest) {
                is RestState.Running -> rest.endsAt
                RestState.Idle ->
                    draft.stopwatch?.let { stopwatch ->
                        stopwatch.targetSeconds?.let { stopwatch.startedAt.plusSeconds(it.toLong()) }
                    }
            }

        /**
         * Whether the phone gongs at a cue (issue #214): always when it records itself; when the watch
         * records, only while the live workout screen is resumed — the watch already vibrates, so a
         * pocketed phone stays quiet and nothing is duplicated.
         */
        fun shouldPlayPhoneCue(
            draft: WorkoutDraft,
            liveScreenResumed: Boolean,
        ): Boolean = draft.recorder != HealthRecorder.Watch || liveScreenResumed
    }
}

/**
 * `setExactAndAllowWhileIdle` with `SCHEDULE_EXACT_ALARM`. Without that grant the alarm is inexact: the
 * chronometer still counts and the sound may be late (PLAN.md section 15).
 */
class SystemAlarmScheduler(
    private val context: Context,
) : AlarmScheduler {
    private val alarms: AlarmManager = checkNotNull(context.getSystemService(AlarmManager::class.java))

    override fun schedule(
        id: Int,
        atMillis: Long,
    ) {
        val intent = pending(id, atMillis)
        try {
            if (alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, intent)
                return
            }
        } catch (ignored: SecurityException) {
            // The grant went away between the check and the call; fall through to the inexact alarm.
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, intent)
    }

    override fun cancel(id: Int) = alarms.cancel(pending(id, 0))

    /** Extras do not take part in matching, so [cancel] finds the alarm [schedule] set. */
    private fun pending(
        id: Int,
        atMillis: Long,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            id,
            Intent(context, RestAlarmReceiver::class.java).putExtra(EXTRA_AT, atMillis),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}

/** The alarm fired: post the rest-end notification with its sound, unless the service already played it. */
class RestAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (RestCue.claim(intent.getLongExtra(EXTRA_AT, 0))) TrainingNotifications.postCue(context)
    }
}

/**
 * One sound per cue in this process: the service and the alarm receiver both reach the end of a rest, and
 * whichever claims the timestamp first plays it. A fresh process after death has not claimed anything.
 */
object RestCue {
    private val last = AtomicLong(Long.MIN_VALUE)

    fun claim(atMillis: Long): Boolean = last.getAndSet(atMillis) != atMillis
}

private const val EXTRA_AT = "dev.stammkneipe.makarra.extra.CUE_AT"
