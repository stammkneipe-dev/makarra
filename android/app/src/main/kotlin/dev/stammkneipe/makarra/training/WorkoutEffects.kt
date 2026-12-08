package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutEffect
import java.time.Instant

/** Start, refresh, or stop [WorkoutService]. An interface so the effect rules run on the JVM. */
interface ServiceControl {
    /** Starts the service if needed; it then reads the saved draft and redraws its notification. */
    fun refresh()

    fun stop()
}

/**
 * The live workout's [EffectHandler] (issues #156 and #157). The alarm follows the saved draft, not the
 * effect alone: after every change the one alarm is set to [RestAlarm.cueAt] when that lies ahead, else
 * cancelled. So `RestStarted` replaces the alarm, `SkipRest` and a finished stopwatch cancel it, a stopwatch
 * with a target sets its cue, and a watch-recorded workout never sets one. `Discarded` and `DraftCleared`
 * cancel the alarm and stop the service.
 */
class WorkoutEffects(
    private val alarm: RestAlarm,
    private val service: ServiceControl,
    private val clock: () -> Instant,
) : EffectHandler {
    override fun handle(
        effect: WorkoutEffect,
        draft: WorkoutDraft?,
    ) {
        val ended = effect == WorkoutEffect.Discarded || effect == WorkoutEffect.DraftCleared
        if (draft == null || ended) {
            alarm.cancel()
            service.stop()
            return
        }
        val cue = RestAlarm.cueAt(draft)
        if (cue != null && cue.isAfter(clock())) alarm.schedule(cue) else alarm.cancel()
        service.refresh()
    }
}
