package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

interface TokenStore {
    suspend fun load(): String?

    suspend fun save(token: String)

    suspend fun clear()
}

interface DraftStore {
    suspend fun load(): WorkoutDraft?

    suspend fun save(draft: WorkoutDraft?)
}

enum class OutboxKind {
    CreateSession,
    PatchPlan,
    DeletePlan,

    /** Releases a started plan's server lock after a discarded workout; queued only when offline. */
    CancelPlan,
    CreateBodyweight,
    PatchBodyweight,
    DeleteBodyweight,
    CreatePlan,
    PatchTemplate,
    DeleteSession,

    /** Edits of a logged workout from the history (iOS `WorkoutEditor`); each targets a row the server has. */
    PatchSession,
    PatchSet,
    DeleteSet,
    DeleteSessionExercise,
    DeleteTemplate,
}

data class OutboxEntry(
    val id: LocalId,
    val kind: OutboxKind,
    val payloadJson: String,
    val createdAt: Instant,
    val attempts: Int,
)

/** A queued row the server refused for good. It stays stored, is not sent again, and says why. */
data class ParkedEntry(
    val entry: OutboxEntry,
    val reason: String,
)

interface Outbox {
    suspend fun enqueue(entry: OutboxEntry)

    /** Rows still to send, oldest first. Parked rows are not part of it. */
    suspend fun pending(): List<OutboxEntry>

    suspend fun markAttempt(
        id: LocalId,
        attempts: Int,
    )

    suspend fun remove(id: LocalId)

    /** Keeps [id] stored but takes it out of [pending], with a [reason] a screen can show. */
    suspend fun park(
        id: LocalId,
        reason: String,
    )

    /**
     * In one transaction: removes every pending row [matches] and enqueues [replacement]. Returns whether
     * any row matched. A process failure cannot leave the queue with the matches removed and no replacement.
     */
    suspend fun supersede(
        matches: (OutboxEntry) -> Boolean,
        replacement: OutboxEntry,
    ): Boolean

    /** Parked rows, oldest first. */
    suspend fun parked(): List<ParkedEntry>
}

data class Idempotent<T>(
    val value: T,
    val replayed: Boolean,
)

/**
 * The JSON API. Implementations send `Authorization: Bearer` and `Accept-Language`.
 * A 401 is [ApiFailure.Unauthorized] and does not retry.
 */
interface MakarraApi {
    suspend fun profile(): Profile

    suspend fun updateProfile(patch: ProfilePatch): Profile

    /** [includeArchived] also lists the user's archived own exercises (`include_archived=true`). */
    suspend fun exercises(
        locale: String,
        includeArchived: Boolean = false,
        /** `active` filters to the active gym (ADR-038). Null omits the parameter, so old lists stay whole. */
        gym: String? = null,
    ): List<Exercise>

    /**
     * `GET /api/exercises/{id}/similar` (issue #276): ranked swap candidates from the server, which
     * owns the ranking. The app falls back to its cached catalog when this fails offline.
     * [gym] is `active` when a gym is active; the Worker always ranks by the active gym either way.
     */
    suspend fun similarExercises(
        id: String,
        gym: String? = null,
    ): List<Exercise>

    /**
     * `GET /api/session-proposal` (issue #285): the session for the tapped muscles, ranked by the
     * server. Unknown muscle ids the server does not know are skipped there.
     */
    suspend fun sessionProposal(
        muscles: List<Muscle>,
        limit: Int = 5,
    ): List<SessionProposalEntry>

    /** Gym profiles and the one active choice (#291); the picker and swaps prefer its equipment. */
    suspend fun gyms(): List<Gym>

    suspend fun createGym(body: GymWrite): Gym

    suspend fun updateGym(
        id: String,
        body: GymWrite,
    ): Gym

    suspend fun deleteGym(id: String)

    /** `PUT /api/gyms/{id}/active`: clears the old active gym on the server. */
    suspend fun activateGym(id: String): Gym

    /** `DELETE /api/gyms/active`: clears the active gym without deleting any gym (#363). */
    suspend fun clearActiveGym()

    suspend fun exercise(
        id: String,
        locale: String,
    ): Exercise

    /** A 409 with `details.reason` `catalog_name` or `own_name` is [ApiFailure.Conflict]. */
    suspend fun createExercise(body: OwnExerciseWrite): Exercise

    /** Own exercises only; a global row or a taken name is [ApiFailure.Conflict]. */
    suspend fun updateExercise(
        id: String,
        patch: ExercisePatch,
    ): Exercise

    suspend fun sessions(
        type: WorkoutType?,
        includeSwim: Boolean,
        limit: Int,
        before: String?,
    ): List<Session>

    suspend fun createStrength(body: NewStrengthSession): Idempotent<StrengthSession>

    suspend fun createBike(body: NewBikeSession): Idempotent<BikeSession>

    suspend fun createSwim(body: NewSwimSession): Idempotent<SwimSession>

    suspend fun deleteSession(id: String)

    /** `GET /api/sessions/{id}`: one workout as the server stores it, read again after each edit. */
    suspend fun session(id: String): Session

    /**
     * `PATCH /api/sessions/{id}` with one field of [change]; the answer is the whole session. Superset links
     * go through [SessionChange.Order] too, so a link that changes several entries is one atomic request.
     */
    suspend fun updateSession(
        id: String,
        change: SessionChange,
    ): Session

    /** `POST /api/sessions/{id}/exercises`: appends an exercise with its sets to a logged strength workout. */
    suspend fun addSessionExercise(
        sessionId: String,
        body: NewSessionExercise,
    ): SessionExercise

    suspend fun deleteSessionExercise(id: String)

    /** `POST /api/session-exercises/{id}/sets`; [warmup] appends a warm-up. */
    suspend fun addSet(
        entryId: String,
        set: NewSet,
        warmup: Boolean,
    ): SetEntry

    /** `PATCH /api/sets/{id}` with only the fields [patch] carries. */
    suspend fun updateSet(
        id: String,
        patch: SetPatch,
    ): SetEntry

    suspend fun deleteSet(id: String)

    suspend fun plans(
        from: CalendarDate,
        to: CalendarDate,
    ): List<Plan>

    /**
     * `GET /api/endurance-plans`; empty on a server without the route, so the read-only
     * endurance section simply stays away on an old Worker.
     */
    suspend fun endurancePlans(
        from: CalendarDate,
        to: CalendarDate,
    ): List<EndurancePlan> = emptyList()

    suspend fun updatePlanStatus(
        id: String,
        status: PlanStatus,
        sessionId: String?,
        swappedExerciseIds: List<String> = emptyList(),
    ): Plan

    /** `PATCH /api/plans/{id}` with a new date: one unit moves, its program or routine stays. */
    suspend fun movePlan(
        id: String,
        plannedOn: CalendarDate,
        expectedUpdatedAt: String? = null,
    ): Plan

    /** `PATCH /api/plans/{id}` with a replaced exercise list; the plan's revision guards the write. */
    suspend fun editPlanExercises(
        id: String,
        exercises: List<TemplateExercise>,
        expectedUpdatedAt: String? = null,
    ): Plan

    /** `GET /api/plan-editing`: null on a server without the plan-editing routes. */
    suspend fun planEditing(): PlanEditing?

    /** `POST /api/plans/{id}/start`: the server-side lock of a unit that is being trained. */
    suspend fun startPlan(id: String): Plan

    /**
     * `POST /api/plans/{id}/cancel`: unlocks a started unit that was given up. [expectedStartedAt]
     * binds it to the session it was started for; a newer session answers `409 stale` and stays.
     */
    suspend fun cancelPlan(
        id: String,
        expectedStartedAt: String? = null,
    ): Plan

    /** `POST /api/plan-series/preview`: read-only, returns the concrete affected units. */
    suspend fun previewPlanSeries(body: PlanSeriesPreviewRequest): SeriesPreview

    /** `POST /api/plan-series/apply`: writes the previewed change only under its revision. */
    suspend fun applyPlanSeries(body: PlanSeriesApplyRequest): SeriesApplied

    suspend fun deletePlan(id: String)

    /** `POST /api/plans`: a one-off plan. A retry with the same `client_request_id` replays (200). */
    suspend fun createPlan(body: NewPlan): Idempotent<Plan>

    suspend fun templates(): List<Template>

    suspend fun createTemplate(body: TemplateWrite): Idempotent<Template>

    suspend fun updateTemplate(
        id: String,
        body: TemplateWrite,
    ): Template

    suspend fun deleteTemplate(id: String)

    /** `POST /api/sessions/{id}/template` ("Als Vorlage speichern"): a template from one session's logged sets. */
    suspend fun templateFromSession(
        sessionId: String,
        title: String,
    ): Template

    suspend fun programs(locale: String): List<Program>

    /**
     * `GET /api/ready-workouts` (ADR-037, ADR-038): built-in single workouts. [gym] `active` keeps
     * those the active gym can do; omitted, the app filters by its own equipment.
     */
    suspend fun readyWorkouts(
        locale: String,
        gym: String? = null,
    ): List<ReadyWorkout>

    /** `POST /api/ready-workouts/{id}/plan`: a normal plan, started like any other; 200 is a replay. */
    suspend fun planReadyWorkout(
        id: String,
        body: ReadyWorkoutPlan,
    ): Idempotent<Plan>

    suspend fun program(
        id: String,
        locale: String,
    ): Program

    /** Own programs only; a built-in one is [ApiFailure.Conflict]. Running programs keep their copy. */
    suspend fun updateProgram(
        id: String,
        patch: ProgramPatch,
    ): Program

    /** `POST /api/programs` from own templates; the server copies each template with default rules. */
    suspend fun createProgram(body: NewProgram): Idempotent<Program>

    /** Own programs only; a built-in one is [ApiFailure.Conflict]. A running copy stays. */
    suspend fun deleteProgram(id: String)

    suspend fun currentProgramRun(): ProgramRun?

    suspend fun startProgramRun(body: NewProgramRun): Idempotent<ProgramRun>

    /** `POST /api/program-runs` with `repeat_of`: the same copy again, its end weights as start weights. */
    suspend fun repeatProgramRun(body: RepeatProgramRun): Idempotent<ProgramRun>

    /** `PATCH /api/program-runs/{id}`, one change per call like iOS `ProgramRunPatch`. */
    suspend fun updateProgramRun(
        id: String,
        patch: ProgramRunPatch,
    ): ProgramRun

    suspend fun nextProgramPlan(runId: String): Plan

    suspend fun bodyweight(): List<Bodyweight>

    suspend fun createBodyweight(body: NewBodyweight): Bodyweight

    suspend fun updateBodyweight(
        id: String,
        body: NewBodyweight,
    ): Bodyweight

    /**
     * `PATCH /api/bodyweight/{id}` with `weight_kg` only, so the row keeps its notes. The Health Connect
     * import uses it after a 409 `measured_on_taken`, like iOS `HealthSync.save`.
     */
    suspend fun updateBodyweightWeight(
        id: String,
        weightKg: Double,
    ): Bodyweight

    suspend fun deleteBodyweight(id: String)

    suspend fun trend(weeks: Int): TrendResponse

    suspend fun weeks(weeks: Int = 8): WeeksResponse

    suspend fun progression(): ProgressionOverview

    suspend fun history(exerciseId: String): ExerciseHistory

    suspend fun personalBest(exerciseId: String): PersonalBest

    /**
     * `GET /api/exercises/{id}/progression`: the next-session suggestion the live workout prefills weights from
     * (#125). Null when the suggestion `kind` is newer than this build.
     */
    suspend fun exerciseProgression(exerciseId: String): Progression?

    suspend fun muscleVolume(weeks: Int): MuscleVolume

    suspend fun exerciseSettings(exerciseId: String): ExerciseSettings

    suspend fun putExerciseSettings(
        exerciseId: String,
        settings: List<ExerciseSetting>,
    ): ExerciseSettings

    suspend fun tokens(): List<ApiTokenInfo>

    suspend fun revokeToken(id: String)

    suspend fun exportJson(): String

    suspend fun deleteAccount(email: String)

    suspend fun entitlement(): Entitlement

    suspend fun redeemCode(code: String): CodeRedemption

    suspend fun exchangeHandoff(
        code: String,
        deviceName: String,
    ): IssuedToken

    /** Connection state; [StravaConnection.enabled] is false while the deployment has no client. */
    suspend fun stravaConnection(): StravaConnection = StravaConnection(enabled = false, connected = false)

    /** Local preview only: no token and no network beyond the Worker. */
    suspend fun stravaPreview(request: StravaPreviewRequest): StravaPreview = stravaUnavailable()

    /** The one send; a repeated call answers the stored record instead of sending again. */
    suspend fun stravaExport(request: StravaExportRequest): StravaExportRecord = stravaUnavailable()

    /** The stored record of one session, or null before any export. */
    suspend fun stravaExportRecord(sessionId: String): StravaExportRecord? = null

    suspend fun disconnectStrava() = Unit

    /** The default of a fake or an old server: the route is not there. */
    fun stravaUnavailable(): Nothing = throw ApiFailure.NotFound(ErrorBody(ErrorCode.NotFound, "No such route.", null))
}

data class TemplateWrite(
    val clientRequestId: String,
    val title: String,
    val notes: String?,
    val weekdays: List<Weekday>,
    val weights: TemplateWeights,
    val paused: Boolean,
    val exercises: List<TemplateExercise>,
)

/** `PATCH /api/programs/{id}` with the text fields; the server keeps every other field as it is. */
data class ProgramPatch(
    val title: String,
    val description: String?,
)

@Serializable
data class NewProgramRun(
    @SerialName("client_request_id") val clientRequestId: String,
    @SerialName("program_id") val programId: String,
    val weekdays: List<Weekday>,
    val progressive: Boolean,
    val replace: Boolean,
    /** Empty lets the server take the heaviest set of the last session with each exercise. */
    @SerialName("start_weights") val startWeights: List<StartWeight> = emptyList(),
)

/** `POST /api/program-runs` for a finished run ("Wiederholen"): `repeat_of` instead of `program_id`. */
@Serializable
data class RepeatProgramRun(
    @SerialName("client_request_id") val clientRequestId: String,
    @SerialName("repeat_of") val repeatOf: String,
    val weekdays: List<Weekday>,
    val progressive: Boolean,
    val replace: Boolean,
    @SerialName("start_weights") val startWeights: List<StartWeight> = emptyList(),
)

/** One change of a running program. The server re-plans from tomorrow for [ChangeDays]. */
sealed interface ProgramRunPatch {
    /** Empty means no fixed days: the next session starts whenever the user wants. */
    data class ChangeDays(
        val weekdays: List<Weekday>,
    ) : ProgramRunPatch

    data class SetProgressive(
        val progressive: Boolean,
    ) : ProgramRunPatch

    /** `status: ended`: deletes the run's open plans, done ones stay. */
    data object End : ProgramRunPatch

    /** `dismissed: true`: closes a finished run's summary. */
    data object Dismiss : ProgramRunPatch
}

/**
 * `POST /api/plans`. [exercises] use the template exercise shape: `PlanCreate.exercises` and
 * `TemplateCreate.exercises` share one schema (src/plan-schemas.ts).
 */
@Serializable
data class NewPlan(
    @SerialName("client_request_id") val clientRequestId: String,
    @SerialName("planned_on") val plannedOn: CalendarDate,
    val title: String,
    val notes: String?,
    val exercises: List<TemplateExercise>,
)

/** One workout of a composed program: an own template the server copies now. */
@Serializable
data class NewProgramWorkout(
    val title: String,
    @SerialName("template_id") val templateId: String,
)

/** `POST /api/programs` as the iOS composer sends it. Null [deloadWeek] is no lighter week. */
@Serializable
data class NewProgram(
    @SerialName("client_request_id") val clientRequestId: String,
    val title: String,
    @SerialName("sessions_per_week") val sessionsPerWeek: Int,
    val weeks: Int,
    @SerialName("deload_week") val deloadWeek: Int?,
    val workouts: List<NewProgramWorkout>,
)

/** One typed start weight of a program run, in kg; per dumbbell for a dumbbell program. */
@Serializable
data class StartWeight(
    @SerialName("exercise_id") val exerciseId: String,
    @SerialName("weight_kg") val weightKg: Double,
)

sealed class ApiFailure(
    message: String,
    failure: Throwable? = null,
) : Exception(message, failure) {
    class Unauthorized(
        val body: ErrorBody?,
    ) : ApiFailure("unauthorized")

    class Validation(
        val body: ErrorBody,
    ) : ApiFailure(body.message)

    class NotFound(
        val body: ErrorBody,
    ) : ApiFailure(body.message)

    class Conflict(
        val body: ErrorBody,
    ) : ApiFailure(body.message)

    class Forbidden(
        val body: ErrorBody,
    ) : ApiFailure(body.message)

    class Unavailable(
        val retryAfterSeconds: Int?,
    ) : ApiFailure("unavailable")

    /** 426: this build is below the platform's minimum. The session and the outbox stay (ADR-027). */
    class ClientOutdated(
        val body: ErrorBody,
    ) : ApiFailure(body.message)

    class Http(
        val status: Int,
        val body: ErrorBody?,
    ) : ApiFailure("http $status")

    class Network(
        failure: Throwable,
    ) : ApiFailure(failure.message ?: "network", failure)
}

/** Health Connect `clientRecordVersion` of a strength write the phone recorded itself (ADR-022). */
const val PHONE_RECORD_VERSION = 1L

/**
 * Health Connect `clientRecordVersion` of a write for a watch-recorded workout (ADR-021): higher
 * than the phone's, so it replaces any record the watch platform inserted under the same
 * `clientRecordId` instead of sitting beside it.
 */
const val WATCH_RECORD_VERSION = 2L

interface HealthSink {
    suspend fun writeStrength(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        title: String,
        heartRate: List<HeartSample>,
    )

    /** A strength write at an explicit record [version]; the default delegates at [PHONE_RECORD_VERSION]. */
    suspend fun writeStrength(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        title: String,
        heartRate: List<HeartSample>,
        version: Long,
    ) {
        writeStrength(clientRequestId, start, end, title, heartRate)
    }

    suspend fun writeBike(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        distanceKm: Double?,
        kcal: Int?,
    )

    suspend fun writeSwim(
        clientRequestId: String,
        start: Instant,
        end: Instant,
        distanceM: Int?,
        poolLengthM: Int?,
        kcal: Int?,
    )

    suspend fun writeWeight(
        clientRequestId: String,
        measuredOn: CalendarDate,
        weightKg: Double,
    )
}

/** [fromThisApp]: Makarra wrote the record itself; the import skips it (ADR-022). */
data class ImportedRide(
    val recordId: String,
    val performedOn: CalendarDate,
    val durationMin: Int,
    val distanceKm: Double?,
    val kcal: Int?,
    val fromThisApp: Boolean = false,
)

/** [fromThisApp]: Makarra wrote the record itself; the import skips it (ADR-022). */
data class ImportedSwim(
    val recordId: String,
    val performedOn: CalendarDate,
    val durationMin: Int,
    val distanceM: Int?,
    val poolLengthM: Int?,
    val kcal: Int?,
    val fromThisApp: Boolean = false,
)

/**
 * One weight sample. [measuredAt] picks the latest sample of a Berlin day; a day whose latest sample has
 * [fromThisApp] is skipped, since that weigh-in is already on the server (ADR-022).
 */
data class ImportedWeight(
    val recordId: String,
    val measuredOn: CalendarDate,
    val weightKg: Double,
    val measuredAt: Instant,
    val fromThisApp: Boolean = false,
)

interface HealthSource {
    suspend fun ridesSince(changesToken: String?): HealthBatch<ImportedRide>

    suspend fun swimsSince(changesToken: String?): HealthBatch<ImportedSwim>

    suspend fun weightsSince(changesToken: String?): HealthBatch<ImportedWeight>
}

data class HealthBatch<T>(
    val records: List<T>,
    val nextChangesToken: String,
)

/** Why a [HealthSource] read gave no batch. Nothing was read, so no token may move. */
sealed class HealthReadFailure(
    message: String,
    failure: Throwable? = null,
) : Exception(message, failure) {
    /** The platform refused or expired the changes token: clear it and read the default window again. */
    class TokenRejected : HealthReadFailure("changes token rejected")

    /** Health Connect is unavailable, the read is not granted, or the service failed. */
    class Unreadable(
        failure: Throwable,
    ) : HealthReadFailure(failure.message ?: "health connect", failure)
}

/**
 * Body measurements (#287). Kept apart from [MakarraApi] so the tracking screen's fakes implement
 * only what they use, and the weight API stays the one the outbox knows.
 */
interface MeasurementApi {
    suspend fun measurements(
        kind: String? = null,
        limit: Int? = null,
    ): List<Measurement>

    suspend fun createMeasurement(body: NewMeasurement): Measurement

    suspend fun updateMeasurement(
        id: String,
        body: NewMeasurement,
    ): Measurement

    suspend fun deleteMeasurement(id: String)

    suspend fun measurementTrend(
        kind: String,
        weeks: Int,
    ): MeasurementTrend
}
