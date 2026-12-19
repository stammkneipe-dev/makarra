package dev.stammkneipe.makarra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics

/** One swipe action of a row: what the revealed side says and what it does. */
internal data class SwipeAction(
    val label: String,
    val run: () -> Unit,
    val destructive: Boolean = false,
)

/**
 * A row with iOS-style swipe actions as Material swipe-to-dismiss: [end] runs on a swipe from the end (iOS
 * trailing swipe, delete), [start] on a swipe from the start (iOS leading swipe). The row snaps back after
 * the action; the screen decides whether it leaves. TalkBack gets both actions as custom actions.
 */
@OptIn(ExperimentalMaterial3Api::class) // SwipeToDismissBox is still experimental in Material 3.
@Composable
internal fun SwipeRow(
    modifier: Modifier = Modifier,
    start: SwipeAction? = null,
    end: SwipeAction? = null,
    content: @Composable () -> Unit,
) {
    val swipe = rememberSwipeToDismissBoxState()
    val latestStart = rememberUpdatedState(start)
    val latestEnd = rememberUpdatedState(end)
    LaunchedEffect(swipe.currentValue) {
        when (swipe.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> latestStart.value?.run?.invoke()
            SwipeToDismissBoxValue.EndToStart -> latestEnd.value?.run?.invoke()
            SwipeToDismissBoxValue.Settled -> return@LaunchedEffect
        }
        swipe.snapTo(SwipeToDismissBoxValue.Settled)
    }
    val actions =
        listOfNotNull(start, end).map { action ->
            CustomAccessibilityAction(action.label) { action.run().let { true } }
        }
    SwipeToDismissBox(
        state = swipe,
        backgroundContent = {
            val fromStart = swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val action = if (fromStart) start else end
            val alignment = if (fromStart) Alignment.CenterStart else Alignment.CenterEnd
            Box(Modifier.fillMaxSize().padding(horizontal = Dash.pad), contentAlignment = alignment) {
                if (action != null) {
                    Text(
                        action.label,
                        color = if (action.destructive) MaterialTheme.colorScheme.error else Color.Unspecified,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        },
        enableDismissFromStartToEnd = start != null,
        enableDismissFromEndToStart = end != null,
        modifier = modifier.semantics { if (actions.isNotEmpty()) customActions = actions },
    ) { content() }
}
