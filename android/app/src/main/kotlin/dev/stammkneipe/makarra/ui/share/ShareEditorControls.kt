package dev.stammkneipe.makarra.ui.share

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.kraftSegmentColors
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle
import kotlinx.coroutines.launch

/** A single selection drives the named tabs, swipes and export. */
@Composable
internal fun EditorScaffold(
    state: EditorState,
    preview: @Composable (ShareStyle) -> Unit,
    actions: EditorActions,
) {
    val styles = state.styles
    val pager = rememberPagerState(initialPage = styles.indexOf(state.options.style).coerceAtLeast(0)) { styles.size }
    val options by rememberUpdatedState(state.options)
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager, styles) {
        snapshotFlow { pager.currentPage }.collect { page ->
            styles.getOrNull(page)?.let { if (it != options.style) actions.change(options.copy(style = it)) }
        }
    }
    ShareFrame(
        header = { WorkoutHeader(state, actions, it) },
        preview = {
            HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    preview(styles[page])
                }
            }
        },
        footer = { stacked ->
            if (styles.size > 1) {
                StyleTabs(styles, pager.currentPage) { scope.launch { pager.scrollToPage(it) } }
            }
            BackgroundControls(state, actions, stacked)
            val current = styles.getOrNull(pager.currentPage) == options.style
            ExportButtons(
                stacked = stacked,
                enabled = state.rendered != null && !pager.isScrollInProgress && current,
                save = actions.save,
                share = actions.share,
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StyleTabs(
    styles: List<ShareStyle>,
    page: Int,
    select: (Int) -> Unit,
) {
    PrimaryScrollableTabRow(
        selectedTabIndex = page,
        containerColor = MaterialTheme.colorScheme.background,
        edgePadding = Dash.row,
    ) {
        styles.forEachIndexed { index, style ->
            Tab(
                selected = page == index,
                onClick = { select(index) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.heightIn(min = Dash.touchTarget),
            ) {
                Text(
                    stringResource(style.title),
                    Modifier.padding(horizontal = Dash.row, vertical = Dash.gap),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
    }
}

@Composable
private fun WorkoutHeader(
    state: EditorState,
    actions: EditorActions,
    stacked: Boolean,
) {
    ShareHeader(stringResource(R.string.history_share_photo), actions.close) {
        if (!stacked) AppearanceMenus(state.options, actions.change)
    }
    val row = Modifier.fillMaxWidth().padding(horizontal = Dash.pad)
    if (stacked) {
        Column(row) {
            ExerciseChoice(state.stats, state.options, actions.change)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { FormatMenu(state.options, actions.change) }
                AppearanceMenus(state.options, actions.change)
            }
        }
    } else {
        Row(row, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ExerciseChoice(state.stats, state.options, actions.change) }
            FormatMenu(state.options, actions.change)
        }
    }
}

@Composable
private fun ExerciseChoice(
    stats: WorkoutShareStats,
    options: ShareOptions,
    change: (ShareOptions) -> Unit,
) {
    val featured = stats.featured(options.chosenExercise)
    if (options.style == ShareStyle.Minimal && stats.exercises.size > 1 && featured != null) {
        MenuButton(
            icon = R.drawable.ic_workout,
            label = stringResource(R.string.share_exercise, featured.name),
            items =
                stats.exercises.map {
                    MenuChoice(it.name, it.id == featured.id) { change(options.copy(chosenExercise = it.id)) }
                },
            text = featured.name,
        )
    } else {
        Text(
            dayTitle(stats.date, currentLocale()),
            Modifier.padding(horizontal = Dash.row),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AppearanceMenus(
    options: ShareOptions,
    change: (ShareOptions) -> Unit,
) {
    MenuButton(
        icon = R.drawable.ic_contrast,
        label = stringResource(R.string.share_tint_label, stringResource(options.tint.title)),
        items =
            OverlayTint.entries.map { tint ->
                MenuChoice(stringResource(tint.title), tint == options.tint) { change(options.copy(tint = tint)) }
            },
    )
    MenuButton(
        icon = R.drawable.ic_corner,
        rotation = options.corner.rotation,
        label = stringResource(R.string.share_corner_label, stringResource(options.corner.title)),
        items =
            LockupCorner.entries.map { corner ->
                MenuChoice(stringResource(corner.title), corner == options.corner) {
                    change(options.copy(chosenCorner = corner))
                }
            },
    )
}

private const val QUARTER_TURN = 90f

private val LockupCorner.rotation: Float
    get() =
        when (this) {
            LockupCorner.TopLeading -> 0f
            LockupCorner.TopTrailing -> QUARTER_TURN
            LockupCorner.BottomLeading -> -QUARTER_TURN
            LockupCorner.BottomTrailing -> 2 * QUARTER_TURN
        }

@Composable
private fun FormatMenu(
    options: ShareOptions,
    change: (ShareOptions) -> Unit,
) {
    MenuButton(
        icon = R.drawable.ic_aspect_ratio,
        label = stringResource(R.string.share_format_label, stringResource(options.format.title)),
        items =
            ShareFormat.entries.map { format ->
                MenuChoice(stringResource(format.title), format == options.format) {
                    change(options.copy(format = format))
                }
            },
        text = stringResource(options.format.title),
    )
}

@Composable
private fun MenuButton(
    icon: Int,
    label: String,
    items: List<MenuChoice>,
    text: String? = null,
    rotation: Float = 0f,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (text == null) {
            IconButton(onClick = { open = true }) {
                Icon(painterResource(icon), contentDescription = label, modifier = Modifier.rotate(rotation))
            }
        } else {
            TextButton(
                onClick = { open = true },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.heightIn(min = Dash.touchTarget).semantics { contentDescription = label },
            ) {
                Icon(painterResource(icon), contentDescription = null)
                Text(
                    text,
                    Modifier.weight(1f, fill = false).padding(horizontal = Dash.unit),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(painterResource(R.drawable.ic_expand), contentDescription = null)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.title) },
                    // The chosen entry carries the brand check, never a Material tint.
                    leadingIcon = {
                        if (choice.selected) {
                            Icon(
                                painterResource(R.drawable.ic_check),
                                contentDescription = null,
                                tint = dashColors().kraft,
                            )
                        }
                    },
                    onClick = {
                        open = false
                        choice.pick()
                    },
                    modifier = Modifier.heightIn(min = Dash.touchTarget).semantics { selected = choice.selected },
                )
            }
        }
    }
}

/** One entry of an editor menu; [selected] marks the current choice with a kraft check. */
internal class MenuChoice(
    val title: String,
    val selected: Boolean,
    val pick: () -> Unit,
)

/** Background menu, Photo Picker, stats edge; then "In Galerie sichern" and "Teilen", as iOS `ShareBottomBar`. */
@Composable
private fun BackgroundControls(
    state: EditorState,
    actions: EditorActions,
    stacked: Boolean,
) {
    val row = Modifier.fillMaxWidth().padding(horizontal = Dash.pad, vertical = Dash.unit)
    if (stacked) {
        Column(row) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BackgroundMenu(state.background, actions.background, expanded = true)
                TextButton(
                    onClick = actions.background.pick,
                    modifier = Modifier.heightIn(min = Dash.touchTarget),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) {
                    Icon(painterResource(R.drawable.ic_photo), null)
                    Text(stringResource(R.string.share_pick_photo), Modifier.padding(start = Dash.row))
                }
            }
            LabelPosition(state.options, actions.change, Modifier.fillMaxWidth())
        }
    } else {
        Row(row, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                BackgroundMenu(state.background, actions.background, expanded = false)
            }
            IconButton(onClick = actions.background.pick) {
                Icon(painterResource(R.drawable.ic_photo), stringResource(R.string.share_pick_photo))
            }
            LabelPosition(state.options, actions.change, Modifier.weight(1f))
        }
    }
}

@Composable
private fun BackgroundMenu(
    current: ShareBackground,
    source: BackgroundActions,
    expanded: Boolean,
) {
    val backgrounds =
        listOfNotNull(
            source.camera?.let { MenuChoice(stringResource(R.string.share_camera), false, it) },
            MenuChoice(stringResource(R.string.share_paper), current == ShareBackground.Paper) {
                source.plain(ShareBackground.Paper)
            },
            MenuChoice(stringResource(R.string.share_dark), current == ShareBackground.Dark) {
                source.plain(ShareBackground.Dark)
            },
        )
    val label = stringResource(R.string.share_background)
    val selected = backgrounds.firstOrNull { it.selected }?.title
    MenuButton(R.drawable.ic_camera, label, backgrounds, if (expanded) label else selected)
}

@Composable
private fun LabelPosition(
    options: ShareOptions,
    change: (ShareOptions) -> Unit,
    modifier: Modifier,
) {
    SingleChoiceSegmentedButtonRow(modifier) {
        OverlayEdge.entries.forEachIndexed { index, edge ->
            SegmentedButton(
                selected = edge == options.edge,
                onClick = { change(options.copy(edge = edge)) },
                shape = SegmentedButtonDefaults.itemShape(index, OverlayEdge.entries.size),
                colors = kraftSegmentColors(),
                modifier = Modifier.heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(edge.title)) }
        }
    }
}
