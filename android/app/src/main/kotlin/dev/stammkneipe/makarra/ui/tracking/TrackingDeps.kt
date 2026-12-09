package dev.stammkneipe.makarra.ui.tracking

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.data.MirrorRepository
import dev.stammkneipe.makarra.data.encodeOutboxPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.network.MakarraJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import java.time.Instant

/** The mirrored lists tracking reads offline (PLAN.md section 7). The app hands in `MirrorRepository`. */
interface TrackingMirror {
    suspend fun refreshSessions()

    suspend fun sessions(): List<Session>

    suspend fun refreshBodyweight()

    suspend fun bodyweight(): List<Bodyweight>
}

/** [TrackingMirror] over the app's [MirrorRepository]. */
class MirrorTracking(
    private val mirror: MirrorRepository,
) : TrackingMirror {
    override suspend fun refreshSessions() = mirror.refreshSessions()

    override suspend fun sessions(): List<Session> = mirror.sessions()

    override suspend fun refreshBodyweight() = mirror.refreshBodyweight()

    override suspend fun bodyweight(): List<Bodyweight> = mirror.bodyweight()
}

/**
 * What history, bike, swim, and weight need from the app graph. [flush] sends the outbox; [onUnauthorized]
 * is the one sign-out of PLAN.md section 10.
 */
class TrackingDeps(
    val api: MakarraApi,
    val mirror: TrackingMirror,
    val outbox: Outbox,
    val flush: suspend () -> Unit,
    val clock: () -> Instant,
    val onUnauthorized: suspend () -> Unit,
) {
    fun today(): CalendarDate = DefaultCalendarRules.berlinToday(clock())

    /** Queues [payload] as [kind]; OutboxFlusher sends it once the server answers. */
    suspend fun <T> queue(
        kind: OutboxKind,
        serializer: KSerializer<T>,
        payload: T,
    ) = outbox.enqueue(
        OutboxEntry(
            id = LocalId.random(),
            kind = kind,
            payloadJson = encodeOutboxPayload(serializer, payload),
            createdAt = clock(),
            attempts = 0,
        ),
    )

    /** The payloads of queued [kind] rows that still decode, so a screen can hide a delete not yet sent. */
    suspend fun <T> pending(
        kind: OutboxKind,
        serializer: KSerializer<T>,
    ): List<T> =
        outbox.pending().filter { it.kind == kind }.mapNotNull { entry ->
            try {
                MakarraJson.decodeFromString(serializer, entry.payloadJson)
            } catch (ignored: SerializationException) {
                null
            }
        }
}

/** A failure that means "try again later": the outbox may keep the write. */
internal val ApiFailure.isOffline: Boolean
    get() = this is ApiFailure.Network || this is ApiFailure.Unavailable

/** Where a bike, swim, or weight form is. [Invalid] never reached the API. */
sealed interface FormStatus {
    data object Editing : FormStatus

    data object Saving : FormStatus

    data object Saved : FormStatus

    /** Stored in the outbox; it goes out when the server answers. */
    data object Queued : FormStatus

    data class Invalid(
        @param:StringRes val reason: Int,
    ) : FormStatus

    data class Failed(
        val failure: ApiFailure,
    ) : FormStatus
}

/** A 400 or 409 carries a message meant for the user and is shown as-is; the rest map to a string resource. */
@Composable
fun ApiFailure.trackingText(): String =
    when (this) {
        is ApiFailure.Conflict -> body.message
        is ApiFailure.Validation -> body.message
        is ApiFailure.Network, is ApiFailure.Unavailable -> stringResource(R.string.tracking_error_offline)
        else -> stringResource(R.string.tracking_error_unknown)
    }

/** The status line under a form, read by TalkBack when it appears. Nothing while editing or saving. */
@Composable
internal fun StatusText(status: FormStatus) {
    val text =
        when (status) {
            FormStatus.Editing, FormStatus.Saving -> return
            FormStatus.Saved -> stringResource(R.string.tracking_saved)
            FormStatus.Queued -> stringResource(R.string.tracking_queued)
            is FormStatus.Invalid -> stringResource(status.reason)
            is FormStatus.Failed -> status.failure.trackingText()
        }
    val error = status is FormStatus.Invalid || status is FormStatus.Failed
    Text(
        text,
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}
