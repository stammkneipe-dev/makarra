package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The Worker's connection state; it never carries a token or athlete id. */
@Serializable
data class StravaConnection(
    val enabled: Boolean,
    val connected: Boolean,
    @SerialName("connected_at") val connectedAt: String? = null,
    val scope: String? = null,
)

/** The dialog's choice; the account default sends no field at all. */
@Serializable
enum class StravaVisibility {
    @SerialName("account_default")
    AccountDefault,

    @SerialName("followers_only")
    FollowersOnly,

    @SerialName("only_me")
    OnlyMe,
}

@Serializable
data class StravaStartInput(
    val local: String,
    @SerialName("utc_offset_s") val utcOffsetS: Int?,
)

@Serializable
data class StravaPreviewRequest(
    @SerialName("session_id") val sessionId: String,
    val start: StravaStartInput?,
    @SerialName("elapsed_s") val elapsedS: Int?,
)

@Serializable
data class StravaExportRequest(
    @SerialName("session_id") val sessionId: String,
    val start: StravaStartInput?,
    @SerialName("elapsed_s") val elapsedS: Int?,
    val visibility: StravaVisibility,
)

@Serializable
enum class StravaPreviewStatus {
    @SerialName("incomplete")
    Incomplete,

    @SerialName("invalid")
    Invalid,

    @SerialName("ready")
    Ready,
}

@Serializable
data class StravaPreviewIssue(
    val field: String,
    val problem: String,
)

@Serializable
data class StravaPreviewStart(
    val local: String,
    @SerialName("utc_offset_s") val utcOffsetS: Int,
    val utc: String,
)

@Serializable
data class StravaPreviewSummary(
    val sport: String,
    val title: String,
    val start: StravaPreviewStart,
    @SerialName("elapsed_s") val elapsedS: Int,
    @SerialName("distance_m") val distanceM: Double? = null,
)

@Serializable
data class StravaPreview(
    val status: StravaPreviewStatus,
    val missing: List<String>? = null,
    val issues: List<StravaPreviewIssue>? = null,
    val summary: StravaPreviewSummary? = null,
)

@Serializable
data class StravaPreviewResponse(
    val preview: StravaPreview,
)

@Serializable
enum class StravaExportStatus {
    @SerialName("pending")
    Pending,

    @SerialName("sent")
    Sent,

    @SerialName("unknown")
    Unknown,

    @SerialName("failed")
    Failed,
}

@Serializable
data class StravaExportRecord(
    val id: String,
    @SerialName("session_id") val sessionId: String,
    @SerialName("sport_type") val sportType: String,
    val visibility: StravaVisibility,
    val status: StravaExportStatus,
    @SerialName("strava_activity_id") val stravaActivityId: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class StravaExportResponse(
    @SerialName("export") val record: StravaExportRecord,
)

@Serializable
data class StravaDisconnected(
    val disconnected: Boolean,
)

private const val SECONDS_PER_MINUTE = 60

/**
 * What the export dialog holds: the confirmed start, the confirmed duration, the visibility.
 * It derives the wire values but never fills a missing fact from the session.
 */
data class StravaExportDraft(
    val performedOn: CalendarDate,
    val start: LocalDateTime,
    val elapsedMinutes: String,
    val visibility: StravaVisibility = StravaVisibility.AccountDefault,
    val zone: ZoneId = ZoneId.systemDefault(),
) {
    /** YYYY-MM-DDTHH:MM in the device zone, the wall clock the picker shows. */
    val localStart: String
        get() = start.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"))

    /** Seconds east of UTC at that instant, so a DST change is part of the confirmed start. */
    val utcOffsetSeconds: Int
        get() = zone.rules.getOffset(start).totalSeconds

    /** Positive whole minutes only; empty or invalid sends no value. */
    val elapsedSeconds: Int?
        get() = elapsedMinutes.toIntOrNull()?.takeIf { it > 0 }?.times(SECONDS_PER_MINUTE)

    fun previewRequest(sessionId: String): StravaPreviewRequest =
        StravaPreviewRequest(sessionId, StravaStartInput(localStart, utcOffsetSeconds), elapsedSeconds)

    fun exportRequest(sessionId: String): StravaExportRequest =
        StravaExportRequest(sessionId, StravaStartInput(localStart, utcOffsetSeconds), elapsedSeconds, visibility)
}
