package dev.stammkneipe.makarra.ui.settings

import android.content.Context
import dev.stammkneipe.makarra.auth.TokenShape
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Whether the stored token is the app's own (`ft_`, from the account sign-in) or a Talos API key
 * (`stk_v1_`). Only the kind is ever shown.
 */
enum class SignInKind {
    APP_SESSION,
    API_KEY,
    UNKNOWN,
}

/** The kind of [token] by shape only; the value is read here and never stored in the snapshot. */
fun signInKindFor(token: String?): SignInKind {
    val trimmed = token?.trim().orEmpty()
    return when {
        trimmed.isEmpty() -> SignInKind.UNKNOWN
        TokenShape.talosKey(trimmed) != null -> SignInKind.API_KEY
        TokenShape.accept(trimmed) != null && trimmed.startsWith("ft_") -> SignInKind.APP_SESSION
        else -> SignInKind.UNKNOWN
    }
}

/** The host of [baseUrl] and nothing else (no scheme, port or path) for the diagnostics; empty when unparsable. */
fun diagnosticsHost(baseUrl: String): String =
    runCatching { URI(baseUrl).host }
        .getOrNull()
        ?.takeIf { host -> host.isNotEmpty() }
        .orEmpty()

/**
 * What "Über & Diagnose" shows and copies: what is installed and how sync stands. Kinds and counts
 * only — never the token value, the email or a user id (mirrors the iOS snapshot).
 */
data class DiagnosticsSnapshot(
    val appVersion: String,
    val appBuild: Int,
    /** The wear app's version as its newest command batch named it; null until one arrived this process. */
    val watchVersion: String?,
    /** False where this build has no watch transport (the foss flavor): the watch rows read "not available". */
    val watchSupported: Boolean,
    val watchConnected: Boolean,
    /** Host only, no scheme, port or path. */
    val serverHost: String,
    val lastSuccessfulSync: Instant?,
    val pendingOutboxCount: Int?,
    val parkedOutboxCount: Int?,
    val signInKind: SignInKind,
    val osVersion: String,
    val deviceModel: String,
) {
    val appText: String get() = "$appVersion ($appBuild)"

    fun watchVersionText(labels: DiagnosticsLabels): String =
        when {
            !watchSupported -> labels.unavailable
            else -> watchVersion ?: labels.unknown
        }

    fun watchConnectedText(labels: DiagnosticsLabels): String =
        when {
            !watchSupported -> labels.unavailable
            watchConnected -> labels.connected
            else -> labels.notReachable
        }

    fun serverText(labels: DiagnosticsLabels): String = serverHost.ifEmpty { labels.unknown }

    fun lastSyncText(labels: DiagnosticsLabels): String = lastSuccessfulSync?.let { formatInstant(it) } ?: labels.never

    fun pendingText(labels: DiagnosticsLabels): String = pendingOutboxCount?.toString() ?: labels.unavailable

    fun parkedText(labels: DiagnosticsLabels): String = parkedOutboxCount?.toString() ?: labels.unavailable

    fun signInText(labels: DiagnosticsLabels): String =
        when (signInKind) {
            SignInKind.APP_SESSION -> labels.appSession
            SignInKind.API_KEY -> labels.apiKey
            SignInKind.UNKNOWN -> labels.unknown
        }

    /** The plain-text summary the copy button puts on the clipboard for support. */
    fun summary(labels: DiagnosticsLabels): String =
        listOf(
            labels.title,
            "${labels.app}: $appText",
            "${labels.watchApp}: ${watchVersionText(labels)}",
            "${labels.watchConnected}: ${watchConnectedText(labels)}",
            "${labels.server}: ${serverText(labels)}",
            "${labels.lastSync}: ${lastSyncText(labels)}",
            "${labels.pending}: ${pendingText(labels)}",
            "${labels.parked}: ${parkedText(labels)}",
            "${labels.signIn}: ${signInText(labels)}",
            "${labels.os}: $osVersion",
            "${labels.device}: $deviceModel",
        ).joinToString("\n")
}

/** The row and summary labels in the app's language, so tests can build a summary with fake labels. */
data class DiagnosticsLabels(
    val title: String,
    val app: String,
    val watchApp: String,
    val watchConnected: String,
    val server: String,
    val lastSync: String,
    val pending: String,
    val parked: String,
    val signIn: String,
    val os: String,
    val device: String,
    val copy: String,
    val copied: String,
    val unknown: String,
    val unavailable: String,
    val never: String,
    val connected: String,
    val notReachable: String,
    val appSession: String,
    val apiKey: String,
    val footer: String,
)

private fun formatInstant(instant: Instant): String =
    DateTimeFormatter
        .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(Locale.getDefault())
        .withZone(ZoneId.systemDefault())
        .format(instant)

/**
 * The last moment a mirror refresh landed or the outbox sent a row, kept in SharedPreferences so
 * the diagnostics can say how sync stands even after a relaunch. Wired in the app graph ([onSynced]
 * of the mirror and the flusher); the token is not in these preferences.
 */
class LastSyncStore(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun record() {
        prefs.edit().putLong(KEY_LAST_SYNC, Instant.now().toEpochMilli()).apply()
    }

    fun last(): Instant? =
        prefs
            .getLong(KEY_LAST_SYNC, 0L)
            .takeIf { millis -> millis > 0L }
            ?.let { millis -> Instant.ofEpochMilli(millis) }

    private companion object {
        const val PREFS_NAME = "makarra-diagnostics"
        const val KEY_LAST_SYNC = "last_sync_at"
    }
}
