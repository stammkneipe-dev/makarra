package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.auth.Session
import dev.stammkneipe.makarra.data.OutboxFlusher
import dev.stammkneipe.makarra.data.PatchPlanPayload
import dev.stammkneipe.makarra.data.encodeOutboxPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.HealthSink
import dev.stammkneipe.makarra.model.HeartSample
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.WATCH_RECORD_VERSION
import dev.stammkneipe.makarra.model.WorkoutCommand
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutEffect
import dev.stammkneipe.makarra.model.WorkoutReducer
import java.time.Instant

sealed interface FinishOutcome {
    data object Posted : FinishOutcome

    data object NothingToPost : FinishOutcome

    data class Failed(
        val failure: ApiFailure,
    ) : FinishOutcome
}

/** What the live workout needs to end a workout; [FinishWorkout] is the one implementation, tests fake it. */
interface Finisher {
    suspend fun finish(): FinishOutcome

    suspend fun discard()

    /** The message of the last refused plan PATCH, once; then null. */
    fun takePlanNotice(): String?

    /** The server id of the session the last [finish] stored, once; then null. "Als Vorlage speichern" posts to it. */
    fun takePostedSessionId(): String? = null
}

/**
 * Finish and discard (issue #159, PLAN.md sections 5 and 7). One `POST /api/sessions` with the draft's
 * `client_request_id`; a retry after a failure sends the same id, and a replayed `200` counts as posted.
 * The draft is deleted only after the session is stored and, for a plan, the plan is marked done or a
 * `PatchPlan` row is queued. The caller stops [WorkoutService] after [FinishOutcome.Posted] and [discard].
 *
 * A plan PATCH that cannot succeed by retrying (`409`, or any answer but network and 503) is not queued:
 * the session exists, so the draft is cleared anyway, and [takePlanNotice] hands its message out once.
 *
 * #166: after [FinishOutcome.Posted], a workout with a recorder and a start is written to [health] from
 * `startedAt` to the finish instant, with the draft's `client_request_id` as `clientRecordId`. The sink
 * never throws, so Health Connect cannot fail the finish.
 *
 * #169: a watch-recorded workout writes at [WATCH_RECORD_VERSION] with the watch's heart series from
 * [FinishHealth.heartSeries]. [FinishHealth.beforeHealth] runs right before that write — the app graph
 * publishes `Saved` there, so the watch sends its series asset, which the series read then picks up.
 */
class FinishWorkout(
    private val drafts: DraftStore,
    private val reducer: WorkoutReducer,
    private val api: MakarraApi,
    private val outbox: Outbox,
    private val clock: () -> Instant,
    private val healthFinish: FinishHealth? = null,
) : Finisher {
    private var planNotice: String? = null
    private var postedSessionId: String? = null

    override fun takePlanNotice(): String? = planNotice.also { planNotice = null }

    override fun takePostedSessionId(): String? = postedSessionId.also { postedSessionId = null }

    override suspend fun finish(): FinishOutcome {
        val draft = drafts.load()
        val effect = draft?.let { reducer.reduce(it, WorkoutCommand.Finish, clock()).effect }
        return if (draft == null || effect !is WorkoutEffect.ReadyToPost) {
            FinishOutcome.NothingToPost
        } else {
            post(draft, effect)
        }
    }

    /**
     * A failed POST leaves the draft and its clientRequestId; a 401 is cleared by the sign-out path. A 401 on
     * the plan PATCH keeps the draft too: a retry replays the stored session.
     */
    private suspend fun post(
        draft: WorkoutDraft,
        ready: WorkoutEffect.ReadyToPost,
    ): FinishOutcome {
        val finishedAt = clock()
        val swapped = draft.exercises.mapNotNull { it.replacesExerciseId }.distinct()
        postedSessionId = null
        val failure =
            try {
                val session = api.createStrength(ready.body).value
                postedSessionId = session.id
                draft.planId?.let { planId -> completePlan(planId, session.id, swapped) }
            } catch (failed: ApiFailure) {
                failed
            }
        if (failure != null) return FinishOutcome.Failed(failure)
        reducer.reduce(draft, WorkoutCommand.MarkPosted, clock())
        drafts.save(null)
        if (draft.recorder == HealthRecorder.Watch) healthFinish?.beforeHealth?.invoke(draft)
        writeHealth(draft, finishedAt)
        return FinishOutcome.Posted
    }

    private suspend fun writeHealth(
        draft: WorkoutDraft,
        end: Instant,
    ) {
        val sink = healthFinish?.sink
        val start = draft.startedAt
        if (sink != null && start != null && draft.recorder != HealthRecorder.Off) {
            if (draft.recorder == HealthRecorder.Watch) {
                val series = healthFinish?.heartSeries?.invoke(draft) ?: emptyList()
                sink.writeStrength(draft.clientRequestId, start, end, draft.title, series, WATCH_RECORD_VERSION)
            } else {
                sink.writeStrength(draft.clientRequestId, start, end, draft.title, emptyList())
            }
        }
    }

    override suspend fun discard() {
        val draft = drafts.load() ?: return
        reducer.reduce(draft, WorkoutCommand.Discard, clock())
        drafts.save(null)
    }

    /**
     * Network or 503: queue the PATCH, the outbox sends it later. 401: returned to the caller. Anything else
     * (409 first): no retry, say why once. Null when the plan is done or queued.
     */
    private suspend fun completePlan(
        planId: String,
        sessionId: String,
        swapped: List<String>,
    ): ApiFailure? =
        try {
            api.updatePlanStatus(planId, PlanStatus.Done, sessionId, swapped)
            null
        } catch (failure: ApiFailure) {
            when (failure) {
                is ApiFailure.Network, is ApiFailure.Unavailable -> queuePlan(planId, sessionId, swapped)
                is ApiFailure.Unauthorized -> Unit
                else -> planNotice = failure.message
            }
            failure.takeIf { it is ApiFailure.Unauthorized }
        }

    private suspend fun queuePlan(
        planId: String,
        sessionId: String,
        swapped: List<String>,
    ) {
        val payload = PatchPlanPayload(planId, PlanStatus.Done, sessionId, swapped)
        outbox.enqueue(
            OutboxEntry(
                id = LocalId.random(),
                kind = OutboxKind.PatchPlan,
                payloadJson = encodeOutboxPayload(PatchPlanPayload.serializer(), payload),
                createdAt = clock(),
                attempts = 0,
            ),
        )
    }
}

/**
 * The Health Connect end of a finish (issue #169): the sink, where a watch-recorded workout gets its
 * heart series, and the step right before the write (publishing `Saved`, so the watch sends that
 * series). One holder keeps the finisher's constructor at the store, the API and the clock.
 */
class FinishHealth(
    val sink: HealthSink?,
    val heartSeries: suspend (WorkoutDraft) -> List<HeartSample> = { emptyList() },
    val beforeHealth: suspend (WorkoutDraft) -> Unit = {},
)

/**
 * [Finisher] for the app: a 401 runs the one sign-out (token, draft, mirror, outbox), and a posted workout
 * flushes the outbox, so a queued `PatchPlan` goes out as soon as the server answers.
 */
class SignedInFinisher(
    private val finish: Finisher,
    private val session: Session,
    private val flusher: OutboxFlusher,
) : Finisher by finish {
    override suspend fun finish(): FinishOutcome {
        val outcome = finish.finish()
        if (outcome is FinishOutcome.Failed && outcome.failure is ApiFailure.Unauthorized) session.signOut()
        if (outcome == FinishOutcome.Posted) flusher.flush()
        return outcome
    }
}
