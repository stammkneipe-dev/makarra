package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.stammkneipe.makarra.R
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

/**
 * #373: the explicit consent in the live workout, bound to the same device-only setting as Einstellungen.
 * One toggleable row: TalkBack reads it as a switch with its state, and a 200% font grows the row, not clips.
 */
@Composable
internal fun KeepScreenOnRow(
    on: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = EDGE, vertical = GAP)
            .heightIn(min = TOUCH_TARGET),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GAP),
    ) {
        Text(
            stringResource(R.string.training_keep_screen_on),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
        )
        Switch(checked = on, onCheckedChange = null)
    }
}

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
