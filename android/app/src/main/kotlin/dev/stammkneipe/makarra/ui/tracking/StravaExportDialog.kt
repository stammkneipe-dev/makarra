package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.StravaExportDraft
import dev.stammkneipe.makarra.model.StravaExportRecord
import dev.stammkneipe.makarra.model.StravaExportStatus
import dev.stammkneipe.makarra.model.StravaPreview
import dev.stammkneipe.makarra.model.StravaPreviewStatus
import dev.stammkneipe.makarra.model.StravaVisibility
import dev.stammkneipe.makarra.ui.Dash
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private const val SECONDS_PER_MINUTE = 60

private fun defaultMinutes(session: Session): String =
    when (session) {
        is Session.Strength -> ""
        is Session.Bike -> session.session.durationMin.toString()
        is Session.Swim -> session.session.durationMin.toString()
    }

/** Null for a time the field cannot read; nothing is guessed. */
private fun draftOf(
    session: Session,
    time: String,
    minutes: String,
    visibility: StravaVisibility,
    zone: ZoneId,
): StravaExportDraft? {
    val parsed = runCatching { LocalTime.parse(time) }.getOrNull()
    val day = runCatching { LocalDate.parse(session.performedOn.iso) }.getOrNull()
    return if (parsed == null || day == null) {
        null
    } else {
        StravaExportDraft(
            performedOn = session.performedOn,
            start = LocalDateTime.of(day, parsed),
            elapsedMinutes = minutes,
            visibility = visibility,
            zone = zone,
        )
    }
}

/** The dialog's fields and answers; one holder keeps the composable short. */
@Stable
internal class StravaExportState(
    private val session: Session,
    private val api: MakarraApi,
) {
    var time by mutableStateOf("18:00")
    var minutes by mutableStateOf(defaultMinutes(session))
    var visibility by mutableStateOf(StravaVisibility.AccountDefault)
    var preview by mutableStateOf<StravaPreview?>(null)
    var record by mutableStateOf<StravaExportRecord?>(null)
    var failure by mutableStateOf<ApiFailure?>(null)
    var busy by mutableStateOf(false)

    private val zone: ZoneId = ZoneId.systemDefault()

    val draft: StravaExportDraft?
        get() = draftOf(session, time, minutes, visibility, zone)

    suspend fun loadRecord() {
        record = runCatching { api.stravaExportRecord(session.id) }.getOrNull()
    }

    suspend fun previewNow() {
        val request = draft?.previewRequest(session.id) ?: return
        busy = true
        try {
            preview = api.stravaPreview(request)
            failure = null
        } catch (thrown: ApiFailure) {
            failure = thrown
        } finally {
            busy = false
        }
    }

    suspend fun sendNow() {
        val request = draft?.exportRequest(session.id) ?: return
        busy = true
        try {
            record = api.stravaExport(request)
            failure = null
        } catch (thrown: ApiFailure) {
            failure = thrown
        } finally {
            busy = false
        }
    }
}

/**
 * One finished workout to Strava: confirmed start time and duration, visibility with the public
 * hint, a preview, and one fixed result. The Worker owns the token and the send.
 */
@Composable
internal fun StravaExportDialog(
    session: Session,
    handle: StravaExportHandle,
    close: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state = remember(session.id) { StravaExportState(session, handle.api) }
    LaunchedEffect(session.id) { state.loadRecord() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.strava_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
                if (state.record == null) {
                    ExportFields(state)
                } else {
                    ResultText(state.record)
                }
            }
        },
        confirmButton = {
            if (state.record == null) {
                TextButton(enabled = !state.busy, onClick = { scope.launch { state.previewNow() } }) {
                    Text(stringResource(R.string.strava_preview))
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(Dash.unit)) {
                if (state.preview?.status == StravaPreviewStatus.Ready && state.record == null) {
                    TextButton(enabled = !state.busy, onClick = { scope.launch { state.sendNow() } }) {
                        Text(stringResource(R.string.strava_send_now))
                    }
                }
                TextButton(onClick = close, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                    Text(stringResource(R.string.history_cancel))
                }
            }
        },
    )
}

@Composable
private fun ExportFields(state: StravaExportState) {
    OutlinedTextField(
        value = state.time,
        onValueChange = { state.time = it },
        label = { Text(stringResource(R.string.strava_start_time)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.minutes,
        onValueChange = { state.minutes = it },
        label = { Text(stringResource(R.string.strava_duration_minutes)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Text(stringResource(R.string.strava_visibility), style = MaterialTheme.typography.titleSmall)
    Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
        for (choice in StravaVisibility.entries) {
            FilterChip(
                selected = choice == state.visibility,
                onClick = { state.visibility = choice },
                label = { Text(stringResource(visibilityLabel(choice))) },
            )
        }
    }
    if (state.visibility == StravaVisibility.AccountDefault) {
        Text(
            stringResource(R.string.strava_visibility_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    state.preview?.let { PreviewText(it) }
    state.failure?.let { Text(it.message.orEmpty(), color = MaterialTheme.colorScheme.error) }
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
                Text(summary.title + " · " + summary.start.local, style = MaterialTheme.typography.bodyMedium)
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
