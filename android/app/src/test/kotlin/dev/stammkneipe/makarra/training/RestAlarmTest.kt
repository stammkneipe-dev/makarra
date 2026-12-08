package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.Stopwatch
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutEffect
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** An [AlarmScheduler] that keeps the alarms it holds, by id. */
class FakeScheduler : AlarmScheduler {
    val alarms = mutableMapOf<Int, Long>()

    override fun schedule(
        id: Int,
        atMillis: Long,
    ) {
        alarms[id] = atMillis
    }

    override fun cancel(id: Int) {
        alarms.remove(id)
    }
}

class FakeService : ServiceControl {
    var running = false
    var refreshes = 0

    override fun refresh() {
        running = true
        refreshes += 1
    }

    override fun stop() {
        running = false
    }
}

/** Issue #156 acceptance on the JVM: the scheduled timestamp, skip cancels it, one alarm id, no alarm for Watch. */
class RestAlarmTest {
    private val now: Instant = Instant.parse("2026-12-08T18:00:00Z")
    private val scheduler = FakeScheduler()
    private val service = FakeService()
    private val effects = WorkoutEffects(RestAlarm(scheduler), service, clock = { now })

    private fun draft(
        rest: RestState = RestState.Idle,
        recorder: HealthRecorder = HealthRecorder.Off,
        stopwatch: Stopwatch? = null,
    ) = WorkoutDraft("app-1", null, "Frei", CalendarDate("2026-12-08"), emptyList(), rest, now, recorder, stopwatch)

    private fun running(seconds: Long) = RestState.Running(now.plusSeconds(seconds), seconds.toInt())

    @Test
    fun scheduleRecordsTheEndTimestampUnderIdOne() {
        RestAlarm(scheduler).schedule(now.plusSeconds(90))
        assertEquals(mapOf(1 to now.plusSeconds(90).toEpochMilli()), scheduler.alarms)
    }

    @Test
    fun restStartedSchedulesTheEndAndKeepsTheServiceRunning() {
        effects.handle(WorkoutEffect.RestStarted(now.plusSeconds(120), 120), draft(running(120)))
        assertEquals(mapOf(RestAlarm.ALARM_ID to now.plusSeconds(120).toEpochMilli()), scheduler.alarms)
        assertEquals(true, service.running)
    }

    @Test
    fun skipCancelsThatTimestamp() {
        effects.handle(WorkoutEffect.RestStarted(now.plusSeconds(120), 120), draft(running(120)))
        effects.handle(WorkoutEffect.RestSkipped, draft())
        assertEquals(emptyMap(), scheduler.alarms)
        assertEquals(true, service.running)
        assertEquals(2, service.refreshes)
    }

    @Test
    fun aSecondRestReplacesTheAlarm() {
        effects.handle(WorkoutEffect.RestStarted(now.plusSeconds(120), 120), draft(running(120)))
        effects.handle(WorkoutEffect.RestStarted(now.plusSeconds(60), 60), draft(running(60)))
        assertEquals(mapOf(RestAlarm.ALARM_ID to now.plusSeconds(60).toEpochMilli()), scheduler.alarms)
    }

    @Test
    fun aWatchRecordedWorkoutSchedulesNoPhoneAlarm() {
        effects.handle(
            WorkoutEffect.RestStarted(now.plusSeconds(120), 120),
            draft(running(120), recorder = HealthRecorder.Watch),
        )
        assertEquals(emptyMap(), scheduler.alarms)
    }

    @Test
    fun aRestThatAlreadyEndedSetsNoAlarm() {
        effects.handle(WorkoutEffect.None, draft(RestState.Running(now.minusSeconds(1), 90)))
        assertEquals(emptyMap(), scheduler.alarms)
    }

    @Test
    fun discardAndClearCancelAndStopTheService() {
        listOf(WorkoutEffect.Discarded, WorkoutEffect.DraftCleared).forEach { ended ->
            effects.handle(WorkoutEffect.RestStarted(now.plusSeconds(120), 120), draft(running(120)))
            effects.handle(ended, draft(running(120)))
            assertEquals(emptyMap(), scheduler.alarms, ended.toString())
            assertEquals(false, service.running, ended.toString())
        }
    }

    @Test
    fun noDraftStopsTheService() {
        service.refresh()
        effects.handle(WorkoutEffect.None, null)
        assertEquals(false, service.running)
    }

    @Test
    fun aStopwatchTargetIsTheCueWhileNoRestRuns() {
        val stopwatch = Stopwatch(LocalId("e"), LocalId("s"), now, targetSeconds = 45, cued = false)
        assertEquals(now.plusSeconds(45), RestAlarm.cueAt(draft(stopwatch = stopwatch)))
        assertNull(RestAlarm.cueAt(draft(stopwatch = stopwatch.copy(targetSeconds = null))))
        assertNull(RestAlarm.cueAt(draft(stopwatch = stopwatch, recorder = HealthRecorder.Watch)))
    }

    @Test
    fun oneCuePerTimestamp() {
        val at = now.plusSeconds(7).toEpochMilli()
        assertEquals(true, RestCue.claim(at))
        assertEquals(false, RestCue.claim(at))
        assertEquals(true, RestCue.claim(at + 1))
    }
}
