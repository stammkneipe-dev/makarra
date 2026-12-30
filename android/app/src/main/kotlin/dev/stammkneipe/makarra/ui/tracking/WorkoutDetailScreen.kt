package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.planning.LocalTemplateSaver
import dev.stammkneipe.makarra.ui.planning.SaveAsTemplateDialog
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle
import dev.stammkneipe.makarra.ui.share.ShareCard

/** The one overlay the detail shows at a time. */
private enum class DetailOverlay {
    None,
    Share,
    Template,
    Delete,
    Order,
    Strava,
}

/**
 * A past workout, iOS `WorkoutDetail`: the sets of a strength workout or the numbers of a ride or swim.
 * The toolbar has "Bearbeiten"/"Fertig" for strength and the "Mehr" menu (Foto teilen, Als Vorlage
 * speichern, Löschen). In edit mode every change is saved at once; see [WorkoutEditorViewModel].
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun WorkoutDetailScreen(
    state: WorkoutEditorState,
    actions: WorkoutEditorActions,
    context: DetailContext,
) {
    var overlay by rememberSaveable { mutableStateOf(DetailOverlay.None) }
    val session = state.session
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { DetailTitle(session) },
                    navigationIcon = { BackButton(context.onBack) },
                    actions = { BarActions(state, actions, context.strava != null) { overlay = it } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
                WorkoutStatus(state, actions::dismissFailure)
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize().imePadding(),
            contentPadding = PaddingValues(horizontal = Dash.edge, vertical = Dash.row),
            verticalArrangement = Arrangement.spacedBy(Dash.pad),
        ) {
            when (session) {
                null -> item { UnavailableWorkout(state) }
                is Session.Strength -> strength(session, state, actions, context) { overlay = DetailOverlay.Order }
                is Session.Bike -> item { RideCard(session.session) }
                is Session.Swim -> item { SwimCard(session.session) }
            }
        }
    }
    Overlay(overlay, state, actions, context) { overlay = DetailOverlay.None }
}

/** "Bearbeiten"/"Fertig" for strength, then the "Mehr" menu, in the iOS toolbar order. */
@Composable
private fun BarActions(
    state: WorkoutEditorState,
    actions: WorkoutEditorActions,
    canExportStrava: Boolean,
    open: (DetailOverlay) -> Unit,
) {
    val session = state.session ?: return
    if (session is Session.Strength) {
        val focus = LocalFocusManager.current
        ProminentButton(
            onClick = {
                focus.clearFocus()
                actions.toggleEditing()
            },
            modifier = Modifier.heightIn(min = Dash.touchTarget),
        ) {
            Text(stringResource(if (state.editing) R.string.history_done else R.string.history_edit))
        }
    }
    MoreMenu(
        strength = session is Session.Strength,
        canSaveTemplate = LocalTemplateSaver.current != null,
        canExportStrava = canExportStrava,
        onShare = { open(DetailOverlay.Share) },
        onSaveTemplate = { open(DetailOverlay.Template) },
        onStrava = { open(DetailOverlay.Strava) },
        onDelete = { open(DetailOverlay.Delete) },
    )
}

@Composable
private fun WorkoutStatus(
    state: WorkoutEditorState,
    onDismiss: () -> Unit,
) {
    val failure = state.failure
    val modifier = Modifier.fillMaxWidth().padding(horizontal = Dash.edge)
    if (failure != null) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { StatusText(FormStatus.Failed(failure)) }
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                Text(stringResource(R.string.tracking_ok))
            }
        }
    } else if (state.queued) {
        Text(
            stringResource(R.string.history_queued),
            modifier.padding(bottom = Dash.row).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Overlay(
    overlay: DetailOverlay,
    state: WorkoutEditorState,
    actions: WorkoutEditorActions,
    context: DetailContext,
    close: () -> Unit,
) {
    val session = state.session
    val strength = state.strength
    val strava = context.strava
    when {
        overlay == DetailOverlay.Delete -> DeleteDialog(close) { actions.delete() }
        session == null -> Unit
        overlay == DetailOverlay.Strava && strava != null -> StravaExportDialog(session, strava, close)
        strength == null -> Unit
        overlay == DetailOverlay.Share -> ShareCard(strength, context.week, onDismiss = close)
        overlay == DetailOverlay.Template -> SaveAsTemplateDialog(strength, onSaved = { close() }, onDismiss = close)
        overlay == DetailOverlay.Order -> OrderSheet(strength.exercises, state.saving, actions, close)
    }
}

@Composable
private fun DeleteDialog(
    close: () -> Unit,
    delete: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.history_delete_title)) },
        text = { Text(stringResource(R.string.history_delete_text)) },
        confirmButton = {
            TextButton(onClick = {
                close()
                delete()
            }) { Text(stringResource(R.string.history_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.history_cancel)) } },
    )
}

private fun LazyListScope.strength(
    session: Session.Strength,
    state: WorkoutEditorState,
    actions: WorkoutEditorActions,
    context: DetailContext,
    onOrder: () -> Unit,
) {
    val workout = session.session
    item(key = "meta") {
        if (state.editing) {
            WorkoutMetaEditor(session, context.today, state.saving, actions)
        } else {
            WorkoutSummary(session)
        }
    }
    items(workout.exercises, key = { it.id }) { entry ->
        if (state.editing) {
            ExerciseEditor(entry, state.saving, actions)
        } else {
            RecordedExercise(entry, actions.letter(entry.id))
        }
    }
    if (state.editing) {
        item(key = "edit-actions") {
            Column(Modifier.padding(bottom = Dash.section), verticalArrangement = Arrangement.spacedBy(Dash.row)) {
                OutlinedButton(
                    onClick = context.onAddExercise,
                    enabled = !state.saving,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                    Text(stringResource(R.string.history_add_exercise), Modifier.padding(start = Dash.row))
                }
                if (workout.exercises.size > 1) {
                    TextButton(
                        onClick = onOrder,
                        modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
                    ) { Text(stringResource(R.string.history_order)) }
                }
            }
        }
    }
}

@Composable
private fun UnavailableWorkout(state: WorkoutEditorState) {
    when {
        state.loading -> Spinner()
        state.failure == null ->
            Text(
                stringResource(R.string.tracking_session_gone),
                Modifier.padding(vertical = Dash.section),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
}

@Composable
private fun DetailTitle(session: Session?) {
    if (session == null) {
        Text(stringResource(R.string.progress_history))
        return
    }
    if (session is Session.Strength) {
        val title = sessionTitle(session)
        val measurer = rememberTextMeasurer()
        BoxWithConstraints {
            val size = measurer.measure(title, LocalTextStyle.current, softWrap = false).size
            if (size.width > constraints.maxWidth) {
                Icon(painterResource(R.drawable.ic_tab_kraft), contentDescription = title)
            } else {
                Text(title)
            }
        }
        return
    }
    Column {
        Text(dayTitle(session.performedOn, currentLocale()), style = MaterialTheme.typography.titleLarge)
        editedOn(session)?.let { day ->
            Text(
                stringResource(R.string.history_edited_on, day),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Suppress("LongParameterList") // One entry per menu item; the call site reads like the menu.
@Composable
private fun MoreMenu(
    strength: Boolean,
    canSaveTemplate: Boolean,
    canExportStrava: Boolean,
    onShare: () -> Unit,
    onSaveTemplate: () -> Unit,
    onStrava: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more), contentDescription = stringResource(R.string.history_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (strength) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.history_share_photo)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_camera), contentDescription = null) },
                    onClick = {
                        open = false
                        onShare()
                    },
                )
                if (canSaveTemplate) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.planning_save_as_template)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_save), contentDescription = null) },
                        onClick = {
                            open = false
                            onSaveTemplate()
                        },
                    )
                }
            }
            if (canExportStrava) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.strava_export_title)) },
                    onClick = {
                        open = false
                        onStrava()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.history_delete), color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                onClick = {
                    open = false
                    onDelete()
                },
            )
        }
    }
}
