package dev.stammkneipe.makarra.training

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Whether the live workout screen is the resumed screen right now (issue #214). The screen sets it
 * from its lifecycle; the workout service reads it when a watch-recorded cue ends, because the phone
 * gong is only for someone looking at the workout — the watch vibrates either way.
 */
object LiveScreenResumed {
    private val resumed = AtomicBoolean(false)

    fun set(value: Boolean) {
        resumed.set(value)
    }

    fun isResumed(): Boolean = resumed.get()
}
