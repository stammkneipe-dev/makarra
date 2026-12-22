package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.StravaExportDraft
import dev.stammkneipe.makarra.model.StravaExportRecord
import dev.stammkneipe.makarra.model.StravaPreview
import dev.stammkneipe.makarra.model.StravaVisibility
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val DEFAULT_START_HOUR = 18

/** A neutral time the user must check; the session date is the only fact taken from the row. */
private val DEFAULT_START_TIME: LocalTime = LocalTime.of(DEFAULT_START_HOUR, 0)

/** The duration a session already knows: recorded minutes for a ride or swim, none for strength. */
internal fun defaultMinutes(session: Session): String =
    when (session) {
        is Session.Strength -> ""
        is Session.Bike -> session.session.durationMin.toString()
        is Session.Swim -> session.session.durationMin.toString()
    }

/** The training day; a stored session always has a valid calendar date. */
internal fun trainingDay(session: Session): LocalDate =
    runCatching { LocalDate.parse(session.performedOn.iso) }.getOrDefault(LocalDate.now())

/** The wire value is a wall clock without a zone; show it in the device locale. */
internal fun formattedStart(local: String): String {
    val parsed = runCatching { LocalDateTime.parse(local) }.getOrNull() ?: return local
    return parsed.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
}

internal fun formattedDate(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

internal fun formattedTime(time: LocalTime): String = time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

/** The dialog's fields and answers; one holder keeps the composable short. */
@Stable
internal class StravaExportState(
    private val session: Session,
    private val api: MakarraApi,
) {
    var date by mutableStateOf(trainingDay(session))
    var time by mutableStateOf(DEFAULT_START_TIME)
    var minutes by mutableStateOf(defaultMinutes(session))
    var visibility by mutableStateOf(StravaVisibility.AccountDefault)
    var preview by mutableStateOf<StravaPreview?>(null)
    var record by mutableStateOf<StravaExportRecord?>(null)
    var failure by mutableStateOf<ApiFailure?>(null)
    var busy by mutableStateOf(false)

    private val zone: ZoneId = ZoneId.systemDefault()

    val draft: StravaExportDraft
        get() = StravaExportDraft(session.performedOn, LocalDateTime.of(date, time), minutes, visibility, zone)

    suspend fun loadRecord() {
        record = runCatching { api.stravaExportRecord(session.id) }.getOrNull()
    }

    suspend fun previewNow() {
        busy = true
        try {
            preview = api.stravaPreview(draft.previewRequest(session.id))
            failure = null
        } catch (thrown: ApiFailure) {
            failure = thrown
        } finally {
            busy = false
        }
    }

    suspend fun sendNow() {
        busy = true
        try {
            record = api.stravaExport(draft.exportRequest(session.id))
            failure = null
        } catch (thrown: ApiFailure) {
            failure = thrown
        } finally {
            busy = false
        }
    }
}
