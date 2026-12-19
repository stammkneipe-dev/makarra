package dev.stammkneipe.makarra.ui.training

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.stammkneipe.makarra.training.LiveScreenResumed

/**
 * #373: the live screen's device-only options. [keepScreenOn] is the same setting as Einstellungen →
 * Training; [onForeground] rereads it when the screen resumes, so a change made there shows here.
 */
data class LiveScreenOptions(
    val keepScreenOn: Boolean = false,
    val onKeepScreenOnChange: (Boolean) -> Unit = {},
    val onForeground: () -> Unit = {},
)

/** What the options menu's entries open; each asks or shows its own dialog. */
internal class WorkoutOptionChoices(
    val order: () -> Unit,
    val finishEarly: () -> Unit,
    val discard: () -> Unit,
)

/**
 * #214/#373: whether this screen is resumed right now, and [onForeground] runs each time it comes back.
 * The keep-screen-on flag and the phone gong both follow this one answer.
 */
@Composable
internal fun rememberResumed(onForeground: () -> Unit): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                val now = event == Lifecycle.Event.ON_RESUME
                LiveScreenResumed.set(now)
                resumed = now
                if (now) onForeground()
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (resumed) onForeground()
        onDispose {
            LiveScreenResumed.set(false)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    return resumed
}
