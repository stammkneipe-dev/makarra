package dev.stammkneipe.makarra.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.exercises.BackButton

private const val LARGE_FONT = 1.4f

internal val journalPageWidth = 680.dp

/** A single scroll region for entry screens. Profile actions belong to the signed-in tabs. */
@Composable
internal fun JournalPage(
    title: String,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier
            .fillMaxSize()
            .padding(padding)
            .consumeWindowInsets(padding)
            .clipToBounds(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = journalPageWidth).fillMaxSize().verticalScroll(rememberScrollState())) {
            JournalHeader(title, actions = {})
            Column(
                Modifier.padding(horizontal = Dash.edge, vertical = Dash.pad),
                verticalArrangement = Arrangement.spacedBy(Dash.pad),
                content = content,
            )
        }
    }
}

@Composable
internal fun JournalPanelHeading(title: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
        )
        if (LocalDensity.current.fontScale < LARGE_FONT) {
            Image(painterResource(R.drawable.share_plate_mark), null, Modifier.size(Dash.largeTarget))
        }
    }
}

@Composable
internal fun JournalLoading(label: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            },
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(Dash.section), strokeWidth = 2.dp)
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JournalHeader(
    title: String,
    subtitle: String? = null,
    actions: @Composable () -> Unit = { LocalProfileAccess.current?.invoke() },
) {
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
            .heightIn(min = 72.dp)
            .padding(start = Dash.edge, end = Dash.pad, top = Dash.row, bottom = Dash.unit),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                Modifier.fillMaxWidth().semantics { heading() },
                style =
                    MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 36.sp,
                        lineHeight = 42.sp,
                        letterSpacing = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0.sp else (-1).sp,
                    ),
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        actions()
    }
}

/** Graphite stays dark on paper, including the contrast variants for labels and controls. */
@Composable
internal fun JournalPanel(content: @Composable ColumnScope.() -> Unit) {
    MakarraTheme(darkTheme = true) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(Dash.section),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier.padding(Dash.edge),
                verticalArrangement = Arrangement.spacedBy(Dash.pad),
                content = content,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JournalBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
            .heightIn(min = 64.dp)
            .padding(start = Dash.unit, end = Dash.row),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        BackButton(onBack)
        JournalTitle(title, Modifier.weight(1f))
        actions()
    }
}

@Composable
internal fun JournalTitle(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        title,
        modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
    )
}

@Composable
internal fun JournalLink(
    title: String,
    supporting: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dash.largeTarget)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (supporting != null) {
                Text(
                    supporting,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun JournalChoice(
    label: String,
    selected: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = { onToggle(!selected) },
        label = { Text(label, style = MaterialTheme.typography.bodyLarge) },
        leadingIcon =
            if (selected) {
                { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = Color.White) }
            } else {
                null
            },
        colors = kraftChipColors(),
        modifier =
            Modifier.heightIn(min = Dash.touchTarget).semantics {
                role = Role.Checkbox
                toggleableState = ToggleableState(selected)
            },
    )
}
