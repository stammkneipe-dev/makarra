package dev.stammkneipe.makarra.ui.planning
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
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanEditing
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.Weekday
import dev.stammkneipe.makarra.network.MakarraJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import java.time.Instant

/** The mirrored lists planning reads offline (PLAN.md section 7, #217). The app hands in `MirrorRepository`. */
interface PlanningMirror {
    suspend fun refreshPlans(
        from: CalendarDate,
        to: CalendarDate,
    )

    suspend fun plans(): List<Plan>

    suspend fun refreshTemplates()

    suspend fun templates(): List<Template>

    suspend fun refreshEndurance(
        from: CalendarDate,
        to: CalendarDate,
    )

    suspend fun endurancePlans(): List<EndurancePlan>
}

/** [PlanningMirror] over the app's [MirrorRepository]. */
class MirrorPlanning(
    private val mirror: MirrorRepository,
) : PlanningMirror {
    override suspend fun refreshPlans(
        from: CalendarDate,
        to: CalendarDate,
    ) = mirror.refreshPlans(from, to)

    override suspend fun plans(): List<Plan> = mirror.plans()

    override suspend fun refreshTemplates() = mirror.refreshTemplates()

    override suspend fun templates(): List<Template> = mirror.templates()

    override suspend fun refreshEndurance(
        from: CalendarDate,
        to: CalendarDate,
    ) = mirror.refreshEndurance(from, to)

    override suspend fun endurancePlans(): List<EndurancePlan> = mirror.endurancePlans()
}

/**
 * The durable queue for planning writes: [outbox] keeps them across a restart, [flush] sends them when the
 * server answers, and [exclusive] serializes a direct write with the flusher.
 */
class PlanningQueue(
    val outbox: Outbox,
    val flush: suspend () -> Unit,
    val exclusive: suspend (suspend () -> Unit) -> Unit,
)

/**
 * What the planning and program screens need from the app graph. [onUnauthorized] is the one sign-out.
 */
class PlanningDeps(
    val api: MakarraApi,
    val mirror: PlanningMirror,
    val queue: PlanningQueue,
    val clock: () -> Instant,
    val locale: () -> String,
    val onUnauthorized: suspend () -> Unit,
) {
    /** `active` while a gym is active (ADR-038); null leaves the ready workouts unfiltered. */
    var gym: () -> String? = { null }

    /** `GET /api/plan-editing`, cached for the process; null on an older server hides the new actions. */
    var capabilities: suspend () -> PlanEditing? = { null }
}

/** Queues [payload] as [kind]; OutboxFlusher sends it once the server answers. */
internal suspend fun <T> Outbox.queue(
    kind: OutboxKind,
    serializer: KSerializer<T>,
    payload: T,
    at: Instant,
) = enqueue(
    OutboxEntry(
        id = LocalId.random(),
        kind = kind,
        payloadJson = encodeOutboxPayload(serializer, payload),
        createdAt = at,
        attempts = 0,
    ),
)

/** The payload of a queued row, or null when an older app wrote a shape this build no longer reads. */
internal fun <T> decodeOutboxPayload(
    serializer: KSerializer<T>,
    json: String,
): T? =
    try {
        MakarraJson.decodeFromString(serializer, json)
    } catch (ignored: SerializationException) {
        null
    }

/** A failure that means "try again later": a screen keeps the mirror, the outbox may keep the write. */
internal val ApiFailure.isOffline: Boolean
    get() = this is ApiFailure.Network || this is ApiFailure.Unavailable

/** What a planning or program screen shows while it reads from the server. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>

    data class Ready<T>(
        val value: T,
    ) : Load<T>

    data class Failed(
        val failure: ApiFailure,
    ) : Load<Nothing>
}

/** One server call: its value, or the [ApiFailure] the screen shows. */
sealed interface Call<out T> {
    data class Ok<T>(
        val value: T,
    ) : Call<T>

    data class Err(
        val failure: ApiFailure,
    ) : Call<Nothing>
}

/** Runs one signed-in call. A 401 also runs [onUnauthorized], the one sign-out of PLAN.md section 10. */
suspend fun <T> signedIn(
    onUnauthorized: suspend () -> Unit,
    block: suspend () -> T,
): Call<T> =
    try {
        Call.Ok(block())
    } catch (unauthorized: ApiFailure.Unauthorized) {
        onUnauthorized()
        Call.Err(unauthorized)
    } catch (failed: ApiFailure) {
        Call.Err(failed)
    }

/** ISO weekdays as the API stores them: 1 is Monday, 7 is Sunday. */
object Weekdays {
    const val MONDAY = 1
    const val SUNDAY = 7

    val all: List<Weekday> = (MONDAY..SUNDAY).toList()

    fun isValid(day: Int): Boolean = day in MONDAY..SUNDAY

    /** Adds or removes [day]; a value outside 1…7 leaves [days] as they are. */
    fun toggle(
        days: Set<Weekday>,
        day: Int,
    ): Set<Weekday> =
        when {
            !isValid(day) -> days
            day in days -> days - day
            else -> days + day
        }
}

/** A 400 or 409 carries a message meant for the user and is shown as-is; the rest map to a string resource. */
@Composable
fun ApiFailure.planningText(): String =
    when (this) {
        is ApiFailure.Conflict -> body.message
        is ApiFailure.Validation -> body.message
        is ApiFailure.Network, is ApiFailure.Unavailable -> stringResource(R.string.planning_error_offline)
        else -> stringResource(R.string.planning_error_unknown)
    }

/** A failure under a form or list, read by TalkBack when it appears. */
@Composable
internal fun FailureText(failure: ApiFailure) {
    Text(
        failure.planningText(),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}
