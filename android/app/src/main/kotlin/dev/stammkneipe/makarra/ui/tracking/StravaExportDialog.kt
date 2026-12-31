package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.StravaExportRecord
import dev.stammkneipe.makarra.model.StravaExportStatus
import dev.stammkneipe.makarra.model.StravaPreview
import dev.stammkneipe.makarra.model.StravaPreviewStatus
import dev.stammkneipe.makarra.model.StravaVisibility
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalTitle
import dev.stammkneipe.makarra.ui.ProminentButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

private const val SECONDS_PER_MINUTE = 60

/**
 * One finished workout to Strava: confirmed date, time and duration, visibility with the public
 * hint, a preview, and one fixed result. The Worker owns the token and the send.
 */
@OptIn(ExperimentalMaterial3Api::class) // DatePicker, TimePicker and DatePickerDialog are experimental.
@Composable
internal fun StravaExportDialog(
    session: Session,
    handle: StravaExportHandle,
    close: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state = remember(session.id) { StravaExportState(session, handle.api) }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(state.preview, state.failure) {
        if (state.preview != null || state.failure != null) scroll.scrollTo(scroll.maxValue)
    }
    LaunchedEffect(session.id) { state.loadRecord() }
    AlertDialog(
        onDismissRequest = close,
        title = { JournalTitle(stringResource(R.string.strava_export_title)) },
        text = {
            Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(Dash.row)) {
                if (state.record == null) {
                    StartFields(state, onDate = { showDate = true }, onTime = { showTime = true })
                    OutlinedTextField(
                        value = state.minutes,
                        onValueChange = { state.minutes = it },
                        label = { Text(stringResource(R.string.strava_duration_minutes)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    VisibilityChoices(state)
                    state.preview?.let {
                        HorizontalDivider()
                        PreviewText(it)
                    }
                    state.failure?.let {
                        Text(it.message.orEmpty(), color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    ResultText(state.record)
                }
            }
        },
        confirmButton = { ConfirmAction(state, scope) },
        dismissButton = {
            TextButton(onClick = close, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                Text(stringResource(R.string.history_cancel))
            }
        },
    )
    if (showDate) DateDialog(state.date, { state.date = it }, { showDate = false })
    if (showTime) TimeDialog(state.time, { state.time = it }, { showTime = false })
}

/** The date and time rows; the pickers are Material, never a free-text clock. */
@Composable
private fun StartFields(
    state: StravaExportState,
    onDate: () -> Unit,
    onTime: () -> Unit,
) {
    Text(stringResource(R.string.strava_start), style = MaterialTheme.typography.titleMedium)
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
    ) {
        OutlinedButton(onClick = onDate, shape = MaterialTheme.shapes.medium) {
            Text(formattedDate(state.date))
        }
        OutlinedButton(onClick = onTime, shape = MaterialTheme.shapes.medium) {
            Text(formattedTime(state.time))
        }
    }
    Text(
        stringResource(R.string.strava_timezone, ZoneId.systemDefault().id),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** One action: preview first, then the single primary send. */
@Composable
private fun ConfirmAction(
    state: StravaExportState,
    scope: CoroutineScope,
) {
    if (state.record != null) return
    if (state.preview?.status == StravaPreviewStatus.Ready) {
        ProminentButton(enabled = !state.busy, onClick = { scope.launch { state.sendNow() } }) {
            Text(stringResource(R.string.strava_send_now))
        }
    } else {
        ProminentButton(enabled = !state.busy, onClick = { scope.launch { state.previewNow() } }) {
            Text(stringResource(R.string.strava_preview))
        }
    }
}

@Composable
private fun VisibilityChoices(state: StravaExportState) {
    Text(stringResource(R.string.strava_visibility), style = MaterialTheme.typography.titleMedium)
    if (state.visibility == StravaVisibility.AccountDefault) {
        Text(
            stringResource(R.string.strava_visibility_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
    Column(Modifier.selectableGroup()) {
        for (choice in StravaVisibility.entries) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dash.gap),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = Dash.touchTarget)
                        .selectable(
                            selected = choice == state.visibility,
                            role = Role.RadioButton,
                            onClick = { state.visibility = choice },
                        ),
            ) {
                RadioButton(selected = choice == state.visibility, onClick = null)
                Text(stringResource(visibilityLabel(choice)), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

private fun visibilityLabel(choice: StravaVisibility): Int =
    when (choice) {
        StravaVisibility.AccountDefault -> R.string.strava_visibility_default
        StravaVisibility.FollowersOnly -> R.string.strava_visibility_followers
        StravaVisibility.OnlyMe -> R.string.strava_visibility_only_me
    }

@Composable
private fun PreviewText(preview: StravaPreview) {
    when (preview.status) {
        StravaPreviewStatus.Ready -> {
            val summary = preview.summary
            if (summary != null) {
                Text(
                    summary.title + " · " + formattedStart(summary.start.local),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(
                        R.string.strava_preview_duration,
                        summary.elapsedS / SECONDS_PER_MINUTE,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        StravaPreviewStatus.Incomplete ->
            Text(preview.missing.orEmpty().joinToString(", "), style = MaterialTheme.typography.bodyMedium)
        StravaPreviewStatus.Invalid ->
            for (issue in preview.issues.orEmpty()) {
                Text(
                    issue.problem,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
    }
}

@Composable
private fun ResultText(record: StravaExportRecord?) {
    if (record == null) return
    val text =
        when (record.status) {
            StravaExportStatus.Sent -> stringResource(R.string.strava_result_sent)
            StravaExportStatus.Pending -> stringResource(R.string.strava_result_pending)
            StravaExportStatus.Unknown -> stringResource(R.string.strava_result_unknown)
            StravaExportStatus.Failed -> stringResource(R.string.strava_result_failed)
        }
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@OptIn(ExperimentalMaterial3Api::class) // DatePicker is experimental.
@Composable
private fun DateDialog(
    date: LocalDate,
    select: (LocalDate) -> Unit,
    close: () -> Unit,
) {
    val epoch = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val picker = rememberDatePickerState(initialSelectedDateMillis = epoch)
    DatePickerDialog(
        onDismissRequest = close,
        confirmButton = {
            TextButton(
                onClick = {
                    val picked = picker.selectedDateMillis
                    if (picked != null) {
                        select(Instant.ofEpochMilli(picked).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    close()
                },
            ) { Text(stringResource(R.string.tracking_ok)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.history_cancel)) } },
    ) { DatePicker(state = picker) }
}

@OptIn(ExperimentalMaterial3Api::class) // TimePicker is experimental.
@Composable
private fun TimeDialog(
    time: LocalTime,
    select: (LocalTime) -> Unit,
    close: () -> Unit,
) {
    val picker = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = close,
        confirmButton = {
            TextButton(
                onClick = {
                    select(LocalTime.of(picker.hour, picker.minute))
                    close()
                },
            ) { Text(stringResource(R.string.tracking_ok)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.history_cancel)) } },
        text = { TimePicker(state = picker) },
    )
}
