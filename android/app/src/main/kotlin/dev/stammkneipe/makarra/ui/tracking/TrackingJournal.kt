package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.ProminentButton

@Composable
internal fun <T> TrackingChoices(
    options: List<T>,
    selection: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val paired = options.size % 2 == 0 && stackTrackingValues()
    FlowRow(
        Modifier
            .fillMaxWidth()
            .selectableGroup()
            .background(colors.surface, Dash.cardRadius)
            .padding(Dash.unit),
        horizontalArrangement = Arrangement.SpaceEvenly,
        maxItemsInEachRow = if (paired) 2 else options.size,
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
    ) {
        options.forEach { option ->
            val active = option == selection
            val cell = if (paired) Modifier.weight(1f) else Modifier
            Box(
                cell
                    .clip(Dash.controlRadius)
                    .background(if (active) colors.onSurface else Color.Transparent)
                    .selectable(active, role = Role.RadioButton) { onSelect(option) }
                    .sizeIn(minWidth = Dash.largeTarget, minHeight = Dash.touchTarget)
                    .padding(horizontal = Dash.gap, vertical = Dash.unit),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(label(option)),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) colors.surface else colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun TrackingLead(
    label: String,
    value: String? = null,
    labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f).semantics(mergeDescendants = true) { heading() },
            verticalArrangement = Arrangement.spacedBy(Dash.unit),
        ) {
            if (value == null) {
                Text(label, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
            } else {
                Text(label, style = MaterialTheme.typography.labelLarge, color = labelColor)
                Text(value, style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold))
            }
        }
        TrackingPlate()
    }
}

@Composable
internal fun TrackingPlate() {
    if (!stackTrackingValues()) {
        Image(
            painterResource(R.drawable.share_plate_mark),
            contentDescription = null,
            modifier = Modifier.size(Dash.largeTarget),
        )
    }
}

private const val LARGE_TEXT = 1.3f

@Composable
internal fun stackTrackingValues(): Boolean {
    val width = LocalWindowInfo.current.containerSize.width
    return with(LocalDensity.current) { fontScale >= LARGE_TEXT || width.toDp() < 360.dp }
}

@Composable
internal fun TrackingAction(
    label: Int,
    onClick: () -> Unit,
) {
    ProminentButton(onClick, Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun TrackingNotice(
    text: String,
    onDismiss: (() -> Unit)? = null,
    error: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.surface, Dash.controlRadius)
            .padding(horizontal = Dash.gap, vertical = Dash.row),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (error) colors.error else colors.onSurface
        Icon(painterResource(R.drawable.ic_info), contentDescription = null, tint = ink)
        Text(
            text,
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = ink,
        )
        if (onDismiss != null) {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                Text(stringResource(R.string.tracking_ok))
            }
        }
    }
}

@Composable
internal fun TrackingLoading() {
    val label = stringResource(R.string.skeleton_loading)
    LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = label })
}

@Composable
internal fun TrackingEmpty(
    title: Int,
    message: Int,
) {
    JournalPanel {
        TrackingLead(stringResource(title))
        Text(stringResource(message), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun TrackingValue(
    label: String,
    value: String,
) {
    val labelStyle = MaterialTheme.typography.bodyLarge
    val figureStyle = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
    if (stackTrackingValues()) {
        Column(modifier) {
            Text(label, style = labelStyle, color = ink)
            Text(value, style = figureStyle)
        }
    } else {
        Row(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.weight(1f), style = labelStyle, color = ink)
            Text(value, style = figureStyle)
        }
    }
}

@Composable
internal fun TrackingFacts(values: List<String>) {
    if (values.isEmpty()) return
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
    ) {
        values.forEach {
            Text(
                it,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}
