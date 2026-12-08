package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutEffect

/**
 * The one place the live workout's side effects happen (PLAN.md section 7). `LiveWorkoutViewModel` hands it
 * every reducer effect after the draft is saved, together with the saved draft; null means the draft is gone.
 * The reducer and the screens do no side effects of their own.
 */
fun interface EffectHandler {
    fun handle(
        effect: WorkoutEffect,
        draft: WorkoutDraft?,
    )

    companion object {
        /** No service, no alarm: previews and tests that do not look at side effects. */
        val None = EffectHandler { _, _ -> }
    }
}
