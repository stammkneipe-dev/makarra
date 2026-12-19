package dev.stammkneipe.makarra.ui.share

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.kraftSegmentColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The editor's frame: close and the menus on top, the style pager, and the bottom controls (iOS order). */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
internal fun EditorScaffold(
    state: EditorState,
    preview: @Composable (ShareStyle) -> Unit,
    actions: EditorActions,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = actions.close) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.share_close))
                    }
                },
                actions = { TopControls(state.stats, state.options, actions.change) },
            )
        },
        bottomBar = { BottomControls(state, actions) },
    ) { padding ->
        StylePager(state, preview, actions.change, Modifier.padding(padding))
    }
}

@Composable
private fun StylePager(
    state: EditorState,
    preview: @Composable (ShareStyle) -> Unit,
    change: (ShareOptions) -> Unit,
    modifier: Modifier,
) {
    val styles = state.styles
    val pager = rememberPagerState(initialPage = styles.indexOf(state.options.style).coerceAtLeast(0)) { styles.size }
    // The latest options, so a swipe after a format or colour change keeps that change.
    val options by rememberUpdatedState(state.options)
    LaunchedEffect(pager, styles) {
        snapshotFlow { pager.currentPage }.collect { page ->
            styles.getOrNull(page)?.let { if (it != options.style) change(options.copy(style = it)) }
        }
    }
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
            Box(
                Modifier.fillMaxSize().padding(horizontal = Dash.edge, vertical = Dash.row),
                contentAlignment = Alignment.Center,
            ) {
                preview(styles[page])
            }
        }
        if (styles.size > 1) PageDots(styles.size, pager.currentPage)
    }
}

@Composable
private fun PageDots(
    count: Int,
    current: Int,
) {
    Row(Modifier.padding(Dash.row), horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
        repeat(count) { index ->
            val color = if (index == current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        }
    }
}

/** One page: the export of [options] scaled to fit, keeping its aspect ratio. */
@Composable
internal fun StylePreview(
    background: ShareBackground,
    stats: WorkoutShareStats,
    options: ShareOptions,
    texts: ShareTexts,
    revision: Int,
) {
    val bitmap by produceState<Bitmap?>(null, options, stats, revision) {
        value = withContext(Dispatchers.Default) { renderShare(background, stats, options, texts) }
    }
    val label = stringResource(R.string.share_preview, stringResource(options.style.title))
    val hint = stringResource(R.string.share_preview_hint)
    val ratio = options.format.width.toFloat() / options.format.height
    Box(
        Modifier
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(16.dp))
            .semantics {
                contentDescription = label
                stateDescription = hint
            },
        contentAlignment = Alignment.Center,
    ) {
        val shown = bitmap
        if (shown == null) {
            CircularProgressIndicator()
        } else {
            Image(
                shown.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Minimal's exercise, format, text colour and logo corner, in the iOS order. */
@Composable
private fun TopControls(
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
        )
    }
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
        label = stringResource(R.string.share_corner_label, stringResource(options.corner.title)),
        items =
            LockupCorner.entries.map { corner ->
                MenuChoice(stringResource(corner.title), corner == options.corner) {
                    change(options.copy(chosenCorner = corner))
                }
            },
    )
}

@Composable
private fun MenuButton(
    icon: Int,
    label: String,
    items: List<MenuChoice>,
    text: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (text == null) {
            IconButton(onClick = { open = true }) { Icon(painterResource(icon), contentDescription = label) }
        } else {
            TextButton(
                onClick = { open = true },
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label },
            ) {
                Icon(painterResource(icon), contentDescription = null)
                Text(text, Modifier.padding(start = Dash.unit))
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
                    modifier = Modifier.semantics { selected = choice.selected },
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
private fun BottomControls(
    state: EditorState,
    actions: EditorActions,
) {
    val options = state.options
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Dash.edge, vertical = Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            val backgrounds =
                listOfNotNull(
                    actions.background.camera?.let { MenuChoice(stringResource(R.string.share_camera), false, it) },
                    MenuChoice(stringResource(R.string.share_paper), state.background == ShareBackground.Paper) {
                        actions.background.plain(ShareBackground.Paper)
                    },
                    MenuChoice(stringResource(R.string.share_dark), state.background == ShareBackground.Dark) {
                        actions.background.plain(ShareBackground.Dark)
                    },
                )
            MenuButton(R.drawable.ic_camera, stringResource(R.string.share_background), backgrounds)
            IconButton(onClick = actions.background.pick) {
                Icon(
                    painterResource(R.drawable.ic_photo),
                    contentDescription = stringResource(R.string.share_pick_photo),
                )
            }
            Box(Modifier.weight(1f))
            SingleChoiceSegmentedButtonRow {
                OverlayEdge.entries.forEachIndexed { index, edge ->
                    SegmentedButton(
                        selected = edge == options.edge,
                        onClick = { actions.change(options.copy(edge = edge)) },
                        shape = SegmentedButtonDefaults.itemShape(index, OverlayEdge.entries.size),
                        colors = kraftSegmentColors(),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(edge.title)) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            OutlinedButton(
                onClick = actions.save,
                enabled = state.rendered != null,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Icon(painterResource(R.drawable.ic_save), contentDescription = null)
                Text(stringResource(R.string.share_save), Modifier.padding(start = Dash.unit), maxLines = 1)
            }
            Button(
                onClick = actions.share,
                enabled = state.rendered != null,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = dashColors().kraftFill),
            ) {
                Icon(painterResource(R.drawable.ic_share), contentDescription = null)
                Text(stringResource(R.string.share_share), Modifier.padding(start = Dash.unit), maxLines = 1)
            }
        }
    }
}

@Composable
internal fun SavedDialog(
    result: SaveResult,
    onDismiss: () -> Unit,
) {
    val (title, message) =
        when (result) {
            SaveResult.Saved -> R.string.share_saved_title to R.string.share_saved_text
            SaveResult.Failed -> R.string.share_not_saved_title to R.string.share_not_saved_text
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(message)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.planning_ok)) } },
    )
}
