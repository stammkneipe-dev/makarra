package dev.stammkneipe.makarra.network
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ApiTokenInfo
import dev.stammkneipe.makarra.model.BikeSession
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.CodeRedemption
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.EndurancePlanList
import dev.stammkneipe.makarra.model.Entitlement
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseHistory
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExercisePatch
import dev.stammkneipe.makarra.model.ExerciseProgression
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.model.ExerciseSettings
import dev.stammkneipe.makarra.model.ExerciseSuggestions
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.GymList
import dev.stammkneipe.makarra.model.GymWrite
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.IssuedToken
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Measurement
import dev.stammkneipe.makarra.model.MeasurementList
import dev.stammkneipe.makarra.model.MeasurementTrend
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.MuscleRole
import dev.stammkneipe.makarra.model.MuscleVolume
import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.NewMeasurement
import dev.stammkneipe.makarra.model.NewPlan
import dev.stammkneipe.makarra.model.NewProgram
import dev.stammkneipe.makarra.model.NewProgramRun
import dev.stammkneipe.makarra.model.NewSessionExercise
import dev.stammkneipe.makarra.model.NewSet
import dev.stammkneipe.makarra.model.NewStrengthSession
import dev.stammkneipe.makarra.model.NewSwimSession
import dev.stammkneipe.makarra.model.OwnExerciseKind
import dev.stammkneipe.makarra.model.OwnExerciseWrite
import dev.stammkneipe.makarra.model.PersonalBest
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanEditing
import dev.stammkneipe.makarra.model.PlanSeriesApplyRequest
import dev.stammkneipe.makarra.model.PlanSeriesPreviewRequest
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.ProfilePatch
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramPatch
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ProgramRunPatch
import dev.stammkneipe.makarra.model.Progression
import dev.stammkneipe.makarra.model.ProgressionOverview
import dev.stammkneipe.makarra.model.ReadyWorkout
import dev.stammkneipe.makarra.model.ReadyWorkoutPlan
import dev.stammkneipe.makarra.model.RepeatProgramRun
import dev.stammkneipe.makarra.model.SeriesApplied
import dev.stammkneipe.makarra.model.SeriesPreview
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionChange
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SessionProposal
import dev.stammkneipe.makarra.model.SessionProposalEntry
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetPatch
import dev.stammkneipe.makarra.model.StravaConnection
import dev.stammkneipe.makarra.model.StravaExportRecord
import dev.stammkneipe.makarra.model.StravaExportRequest
import dev.stammkneipe.makarra.model.StravaExportResponse
import dev.stammkneipe.makarra.model.StravaPreview
import dev.stammkneipe.makarra.model.StravaPreviewRequest
import dev.stammkneipe.makarra.model.StravaPreviewResponse
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.SwimSession
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateWrite
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.model.toJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

// One override per MakarraApi route (PLAN.md section 6); the port fixes the count, like Ports.kt.

/**
 * [MakarraApi] over OkHttp (PLAN.md section 6, ADR-020, ADR-023). Every method is one [call].
 * No retries: the outbox retries. Nothing here logs the bearer or the handoff code.
 *
 * [baseUrl] has no trailing slash, e.g. `https://makarra.stammkneipe.dev`. [token] is read before every
 * `/api` call; null fails with [ApiFailure.Unauthorized] without a request. [locale] (`de`, `en`, `es`)
 * is the `Accept-Language` of every call.
 */
@Suppress("TooManyFunctions", "LargeClass") // One override per MakarraApi route; the port fixes the count and size.
class OkHttpMakarraApi(
    private val baseUrl: String,
    private val token: suspend () -> String?,
    private val locale: suspend () -> String,
    private val clientVersion: ClientVersion,
    private val onOutdated: (ApiFailure.ClientOutdated) -> Unit = {},
    private val client: OkHttpClient = OkHttpClient(),
) : AppApi {
    private val base: HttpUrl = baseUrl.toHttpUrl()
    private val coachClient by lazy {
        client.newBuilder().readTimeout(COACH_SECONDS, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    override suspend fun aiStatus(): AiStatus = get(AiStatus.serializer(), "api", "coach", "status")

    override suspend fun aiHistory(): AiHistory = get(AiHistory.serializer(), "api", "coach", "history")

    override suspend fun aiClear(revoke: Boolean) = delete("api", "coach", if (revoke) "consent" else "history")

    override suspend fun aiConsent(provider: AiProvider): AiReceipt =
        call(Route("PUT", path("api", "coach", "consent"), body = buildJsonObject { put("provider", provider.id) })) {
            decode(AiReceipt.serializer(), it)
        }

    override suspend fun aiSend(
        text: String,
        answers: AiAnswers?,
        kickoff: Boolean,
    ): AiReply =
        call(Route("POST", path("api", "coach", "messages"), body = messageBody(text, answers, kickoff))) {
            decode(AiReply.serializer(), it)
        }

    /**
     * The coach reply as [CoachEvent]s (coach stream contract). Asks for `text/event-stream`; a worker
     * that still answers JSON yields one [CoachEvent.Done]. `503 coach_offline` and a transport failure
     * end in [CoachEvent.Failed]; any other non-2xx (consent missing, validation) throws [ApiFailure].
     */
    override fun aiStream(
        text: String,
        answers: AiAnswers?,
        kickoff: Boolean,
    ): Flow<CoachEvent> =
        flow {
            val request =
                request(Route("POST", COACH_MESSAGES, body = messageBody(text, answers, kickoff)), EVENT_STREAM)
            val call = coachClient.newCall(request)
            // Closing the chat cancels the collector; that must also stop the blocking read.
            val stop = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
            try {
                call.execute().use { response -> emitAll(coachEvents(response)) }
            } catch (ignored: IOException) {
                // A transport failure is a friendly provider_error, unless the chat closed and cancelled it.
                currentCoroutineContext().ensureActive()
                emit(CoachEvent.Failed(CoachOffline.ProviderError))
            } finally {
                stop?.dispose()
            }
        }.flowOn(Dispatchers.IO)

    private fun coachEvents(response: Response): Flow<CoachEvent> {
        if (response.code in HTTP_OK_RANGE) return coachReply(response.body)
        val body = response.body.string()
        val offline = coachOffline(body).takeIf { response.code == HTTP_UNAVAILABLE }
        if (offline != null) return flowOf(CoachEvent.Failed(offline))
        val failure = failure(response.code, errorBody(body), response.header("Retry-After"))
        if (failure is ApiFailure.ClientOutdated) onOutdated(failure)
        throw failure
    }

    override suspend fun aiDecision(
        card: AiCard,
        accept: Boolean,
    ): AiReceipt {
        val operation = if (accept) "confirm" else "dismiss"
        val body = buildJsonObject { put("token", card.token) }
        return call(Route("POST", path("api", "coach", operation), body = body)) {
            decode(AiReceipt.serializer(), it)
        }
    }

    override suspend fun profile(): Profile = get(Profile.serializer(), "api", "profile")

    override suspend fun updateProfile(patch: ProfilePatch): Profile =
        call(Route("PATCH", path("api", "profile"), body = encode(ProfilePatch.serializer(), patch))) {
            decode(Profile.serializer(), it)
        }

    override suspend fun exercises(
        locale: String,
        includeArchived: Boolean,
        gym: String?,
    ): List<Exercise> {
        val archived = ("include_archived" to "true").takeIf { includeArchived }
        val query = localeQuery(locale) + listOfNotNull(archived, gym?.let { "gym" to it })
        return call(Route("GET", path("api", "exercises"), query)) {
            decode(ExerciseList.serializer(), it).exercises
        }
    }

    override suspend fun similarExercises(
        id: String,
        gym: String?,
    ): List<Exercise> =
        call(Route("GET", path("api", "exercises", id, "similar"), gymQuery(gym))) {
            decode(ExerciseSuggestions.serializer(), it).suggestions
        }

    override suspend fun sessionProposal(
        muscles: List<Muscle>,
        limit: Int,
    ): List<SessionProposalEntry> {
        val query = muscles.map { "muscles" to it.wire } + ("limit" to limit.toString())
        return call(Route("GET", path("api", "session-proposal"), query)) {
            decode(SessionProposal.serializer(), it).proposal
        }
    }

    override suspend fun gyms(): List<Gym> =
        call(Route("GET", path("api", "gyms"))) {
            decode(GymList.serializer(), it).gyms
        }

    override suspend fun createGym(body: GymWrite): Gym =
        call(Route("POST", path("api", "gyms"), body = body.toJson())) {
            decode(Gym.serializer(), it)
        }

    override suspend fun updateGym(
        id: String,
        body: GymWrite,
    ): Gym =
        call(Route("PATCH", path("api", "gyms", id), body = body.toJson())) {
            decode(Gym.serializer(), it)
        }

    override suspend fun deleteGym(id: String) = delete("api", "gyms", id)

    override suspend fun activateGym(id: String): Gym =
        call(Route("PUT", path("api", "gyms", id, "active"))) {
            decode(Gym.serializer(), it)
        }

    override suspend fun clearActiveGym() = delete("api", "gyms", "active")

    override suspend fun exercise(
        id: String,
        locale: String,
    ): Exercise =
        call(Route("GET", path("api", "exercises", id), localeQuery(locale))) {
            decode(Exercise.serializer(), it)
        }

    override suspend fun createExercise(body: OwnExerciseWrite): Exercise =
        call(Route("POST", path("api", "exercises"), body = body.toJson(withKind = true))) {
            decode(Exercise.serializer(), it)
        }

    override suspend fun updateExercise(
        id: String,
        patch: ExercisePatch,
    ): Exercise {
        val body =
            when (patch) {
                is ExercisePatch.Details -> patch.write.toJson(withKind = false)
                is ExercisePatch.Archived -> buildJsonObject { put("archived", patch.archived) }
            }
        return call(Route("PATCH", path("api", "exercises", id), body = body)) { decode(Exercise.serializer(), it) }
    }

    override suspend fun sessions(
        type: WorkoutType?,
        includeSwim: Boolean,
        limit: Int,
        before: String?,
    ): List<Session> {
        val query =
            listOfNotNull(
                "limit" to limit.toString(),
                type?.let { "type" to wireName(WorkoutType.serializer(), it) },
                ("include" to "swim").takeIf { includeSwim },
                before?.let { "before" to it },
            )
        return call(Route("GET", path("api", "sessions"), query)) {
            decode(SessionList.serializer(), it).sessions
        }
    }

    override suspend fun createStrength(body: NewStrengthSession): Idempotent<StrengthSession> =
        create(StrengthSession.serializer(), SESSIONS, tagged("strength", NewStrengthSession.serializer(), body))

    /** No `exercises` key: the server's bike body is a strict object. */
    override suspend fun createBike(body: NewBikeSession): Idempotent<BikeSession> =
        create(BikeSession.serializer(), SESSIONS, tagged("bike", NewBikeSession.serializer(), body))

    override suspend fun createSwim(body: NewSwimSession): Idempotent<SwimSession> =
        create(SwimSession.serializer(), SESSIONS, tagged("swim", NewSwimSession.serializer(), body))

    override suspend fun deleteSession(id: String) = delete("api", "sessions", id)

    override suspend fun session(id: String): Session = get(Session.serializer(), "api", "sessions", id)

    override suspend fun updateSession(
        id: String,
        change: SessionChange,
    ): Session =
        call(Route("PATCH", path("api", "sessions", id), body = change.toJson())) {
            decode(Session.serializer(), it)
        }

    override suspend fun addSessionExercise(
        sessionId: String,
        body: NewSessionExercise,
    ): SessionExercise {
        val json = encode(NewSessionExercise.serializer(), body)
        return call(Route("POST", path("api", "sessions", sessionId, "exercises"), body = json)) {
            decode(SessionExercise.serializer(), it)
        }
    }

    override suspend fun deleteSessionExercise(id: String) = delete("api", "session-exercises", id)

    override suspend fun addSet(
        entryId: String,
        set: NewSet,
        warmup: Boolean,
    ): SetEntry {
        val body = JsonObject(encode(NewSet.serializer(), set).jsonObject + ("warmup" to JsonPrimitive(warmup)))
        return call(Route("POST", path("api", "session-exercises", entryId, "sets"), body = body)) {
            decode(SetEntry.serializer(), it)
        }
    }

    override suspend fun updateSet(
        id: String,
        patch: SetPatch,
    ): SetEntry =
        call(Route("PATCH", path("api", "sets", id), body = patch.toJson())) {
            decode(SetEntry.serializer(), it)
        }

    override suspend fun deleteSet(id: String) = delete("api", "sets", id)

    override suspend fun plans(
        from: CalendarDate,
        to: CalendarDate,
    ): List<Plan> =
        call(Route("GET", path("api", "plans"), listOf("from" to from.iso, "to" to to.iso))) {
            decode(PlanList.serializer(), it).plans
        }

    override suspend fun endurancePlans(
        from: CalendarDate,
        to: CalendarDate,
    ): List<EndurancePlan> =
        call(Route("GET", path("api", "endurance-plans"), listOf("from" to from.iso, "to" to to.iso))) {
            decode(EndurancePlanList.serializer(), it).endurancePlans
        }

    override suspend fun updatePlanStatus(
        id: String,
        status: PlanStatus,
        sessionId: String?,
        swappedExerciseIds: List<String>,
    ): Plan {
        val patch =
            buildJsonObject {
                put("status", wireName(PlanStatus.serializer(), status))
                if (sessionId != null) put("session_id", sessionId)
                if (swappedExerciseIds.isNotEmpty()) {
                    put(
                        "swapped_exercise_ids",
                        buildJsonArray { swappedExerciseIds.forEach { add(JsonPrimitive(it)) } },
                    )
                }
            }
        return call(Route("PATCH", path("api", "plans", id), body = patch)) { decode(Plan.serializer(), it) }
    }

    override suspend fun movePlan(
        id: String,
        plannedOn: CalendarDate,
        expectedUpdatedAt: String?,
    ): Plan {
        val patch =
            buildJsonObject {
                put("planned_on", plannedOn.iso)
                if (expectedUpdatedAt != null) put("expected_updated_at", expectedUpdatedAt)
            }
        return call(Route("PATCH", path("api", "plans", id), body = patch)) { decode(Plan.serializer(), it) }
    }

    override suspend fun editPlanExercises(
        id: String,
        exercises: List<TemplateExercise>,
        expectedUpdatedAt: String?,
    ): Plan {
        val patch =
            buildJsonObject {
                put(
                    "exercises",
                    buildJsonArray {
                        exercises.forEach { add(encode(TemplateExerciseBody.serializer(), it.toBody())) }
                    },
                )
                if (expectedUpdatedAt != null) put("expected_updated_at", expectedUpdatedAt)
            }
        return call(Route("PATCH", path("api", "plans", id), body = patch)) { decode(Plan.serializer(), it) }
    }

    // A 404 is the contract's "older server", not a failure to show: the app keeps its old actions.
    @Suppress("SwallowedException")
    override suspend fun planEditing(): PlanEditing? =
        try {
            call(Route("GET", path("api", "plan-editing"))) { decode(PlanEditingResponse.serializer(), it).planEditing }
        } catch (missing: ApiFailure.NotFound) {
            null
        }

    override suspend fun startPlan(id: String): Plan =
        call(Route("POST", path("api", "plans", id, "start"), body = buildJsonObject {})) {
            decode(Plan.serializer(), it)
        }

    override suspend fun cancelPlan(
        id: String,
        expectedStartedAt: String?,
    ): Plan {
        val body =
            buildJsonObject {
                if (expectedStartedAt != null) put("expected_started_at", expectedStartedAt)
            }
        return call(Route("POST", path("api", "plans", id, "cancel"), body = body)) {
            decode(Plan.serializer(), it)
        }
    }

    override suspend fun previewPlanSeries(body: PlanSeriesPreviewRequest): SeriesPreview {
        val request = encode(PlanSeriesPreviewRequest.serializer(), body)
        return call(Route("POST", path("api", "plan-series", "preview"), body = request)) {
            decode(SeriesPreviewResponse.serializer(), it).preview
        }
    }

    override suspend fun applyPlanSeries(body: PlanSeriesApplyRequest): SeriesApplied {
        val preview = encode(PlanSeriesPreviewRequest.serializer(), body.preview).jsonObject
        val full = JsonObject(preview + ("revision" to JsonPrimitive(body.revision)))
        return call(Route("POST", path("api", "plan-series", "apply"), body = full)) {
            decode(SeriesApplyResponse.serializer(), it).applied
        }
    }

    override suspend fun deletePlan(id: String) = delete("api", "plans", id)

    override suspend fun createPlan(body: NewPlan): Idempotent<Plan> =
        create(Plan.serializer(), path("api", "plans"), encode(PlanBody.serializer(), body.toBody()))

    override suspend fun templates(): List<Template> =
        call(Route("GET", path("api", "templates"))) { decode(TemplateList.serializer(), it).templates }

    override suspend fun createTemplate(body: TemplateWrite): Idempotent<Template> =
        create(Template.serializer(), path("api", "templates"), encode(TemplateBody.serializer(), body.toBody(true)))

    override suspend fun updateTemplate(
        id: String,
        body: TemplateWrite,
    ): Template {
        val patch = encode(TemplateBody.serializer(), body.toBody(withRequestId = false))
        return call(Route("PATCH", path("api", "templates", id), body = patch)) { decode(Template.serializer(), it) }
    }

    override suspend fun deleteTemplate(id: String) = delete("api", "templates", id)

    override suspend fun templateFromSession(
        sessionId: String,
        title: String,
    ): Template {
        val body = buildJsonObject { put("title", title) }
        return call(Route("POST", path("api", "sessions", sessionId, "template"), body = body)) {
            decode(Template.serializer(), it)
        }
    }

    override suspend fun programs(locale: String): List<Program> =
        call(Route("GET", path("api", "programs"), localeQuery(locale))) {
            decode(ProgramList.serializer(), it).programs
        }

    override suspend fun readyWorkouts(
        locale: String,
        gym: String?,
    ): List<ReadyWorkout> =
        call(Route("GET", path("api", "ready-workouts"), localeQuery(locale) + gymQuery(gym))) {
            decode(ReadyWorkoutList.serializer(), it).readyWorkouts
        }

    override suspend fun planReadyWorkout(
        id: String,
        body: ReadyWorkoutPlan,
    ): Idempotent<Plan> {
        val segments = path("api", "ready-workouts", id, "plan")
        return create(Plan.serializer(), segments, encode(ReadyWorkoutPlan.serializer(), body))
    }

    override suspend fun program(
        id: String,
        locale: String,
    ): Program =
        call(Route("GET", path("api", "programs", id), localeQuery(locale))) {
            decode(Program.serializer(), it)
        }

    /** Only `title` and `description`: `ProgramPatch` keeps every key the body leaves out. */
    override suspend fun updateProgram(
        id: String,
        patch: ProgramPatch,
    ): Program {
        val body =
            buildJsonObject {
                put("title", patch.title)
                put("description", patch.description)
            }
        return call(Route("PATCH", path("api", "programs", id), body = body)) { decode(Program.serializer(), it) }
    }

    /** No active run is null: 204, a JSON `null`, `{"run": null}`, or 404. */
    override suspend fun currentProgramRun(): ProgramRun? =
        call(Route("GET", path("api", "program-runs", "current"), notFoundIsEmpty = true)) { reply ->
            val text = reply.body.trim()
            val empty = reply.status == HTTP_NO_CONTENT || reply.status == HTTP_NOT_FOUND
            if (empty || text.isEmpty() || text == "null") null else decode(CurrentRun.serializer(), reply).run
        }

    override suspend fun createProgram(body: NewProgram): Idempotent<Program> =
        create(Program.serializer(), path("api", "programs"), encode(NewProgram.serializer(), body))

    override suspend fun deleteProgram(id: String) = delete("api", "programs", id)

    override suspend fun startProgramRun(body: NewProgramRun): Idempotent<ProgramRun> =
        create(ProgramRun.serializer(), path("api", "program-runs"), encode(NewProgramRun.serializer(), body))

    override suspend fun repeatProgramRun(body: RepeatProgramRun): Idempotent<ProgramRun> =
        create(ProgramRun.serializer(), path("api", "program-runs"), encode(RepeatProgramRun.serializer(), body))

    /** One key per call: `ProgramRunPatch` is strict and every key changes the run. */
    override suspend fun updateProgramRun(
        id: String,
        patch: ProgramRunPatch,
    ): ProgramRun {
        val body =
            buildJsonObject {
                when (patch) {
                    is ProgramRunPatch.ChangeDays ->
                        put("weekdays", buildJsonArray { patch.weekdays.sorted().forEach { add(JsonPrimitive(it)) } })
                    is ProgramRunPatch.SetProgressive -> put("progressive", patch.progressive)
                    ProgramRunPatch.End -> put("status", "ended")
                    ProgramRunPatch.Dismiss -> put("dismissed", true)
                }
            }
        return call(Route("PATCH", path("api", "program-runs", id), body = body)) {
            decode(ProgramRun.serializer(), it)
        }
    }

    override suspend fun nextProgramPlan(runId: String): Plan =
        call(Route("POST", path("api", "program-runs", runId, "next-plan"), body = JsonObject(emptyMap()))) {
            decode(Plan.serializer(), it)
        }

    override suspend fun bodyweight(): List<Bodyweight> =
        call(Route("GET", path("api", "bodyweight"))) { decode(BodyweightList.serializer(), it).entries }

    override suspend fun createBodyweight(body: NewBodyweight): Bodyweight =
        call(Route("POST", path("api", "bodyweight"), body = encode(NewBodyweight.serializer(), body))) {
            decode(Bodyweight.serializer(), it)
        }

    override suspend fun updateBodyweight(
        id: String,
        body: NewBodyweight,
    ): Bodyweight =
        call(Route("PATCH", path("api", "bodyweight", id), body = encode(NewBodyweight.serializer(), body))) {
            decode(Bodyweight.serializer(), it)
        }

    /** Only `weight_kg`: the server keeps `measured_on` and `notes` of the row. */
    override suspend fun updateBodyweightWeight(
        id: String,
        weightKg: Double,
    ): Bodyweight {
        val body = buildJsonObject { put("weight_kg", weightKg) }
        return call(Route("PATCH", path("api", "bodyweight", id), body = body)) { decode(Bodyweight.serializer(), it) }
    }

    override suspend fun deleteBodyweight(id: String) = delete("api", "bodyweight", id)

    override suspend fun trend(weeks: Int): TrendResponse =
        call(Route("GET", path("api", "bodyweight", "trend"), listOf("weeks" to weeks.toString()))) {
            decode(TrendResponse.serializer(), it)
        }

    override suspend fun measurements(
        kind: String?,
        limit: Int?,
    ): List<Measurement> {
        val query =
            buildList {
                if (kind != null) add("kind" to kind)
                if (limit != null) add("limit" to limit.toString())
            }
        return call(Route("GET", path("api", "measurements"), query)) {
            decode(MeasurementList.serializer(), it).entries
        }
    }

    override suspend fun createMeasurement(body: NewMeasurement): Measurement =
        call(Route("POST", path("api", "measurements"), body = encode(NewMeasurement.serializer(), body))) {
            decode(Measurement.serializer(), it)
        }

    override suspend fun updateMeasurement(
        id: String,
        body: NewMeasurement,
    ): Measurement =
        call(Route("PATCH", path("api", "measurements", id), body = encode(NewMeasurement.serializer(), body))) {
            decode(Measurement.serializer(), it)
        }

    override suspend fun deleteMeasurement(id: String) = delete("api", "measurements", id)

    override suspend fun measurementTrend(
        kind: String,
        weeks: Int,
    ): MeasurementTrend =
        call(Route("GET", path("api", "measurements", "trend"), listOf("kind" to kind, "weeks" to weeks.toString()))) {
            decode(MeasurementTrend.serializer(), it)
        }

    override suspend fun weeks(weeks: Int): WeeksResponse =
        call(Route("GET", path("api", "stats", "weeks"), listOf("weeks" to weeks.toString()))) {
            decode(WeeksResponse.serializer(), it)
        }

    override suspend fun progression(): ProgressionOverview =
        call(Route("GET", path("api", "stats", "progression"))) {
            decode(ProgressionOverview.serializer(), it)
        }

    override suspend fun history(exerciseId: String): ExerciseHistory =
        get(ExerciseHistory.serializer(), "api", "exercises", exerciseId, "history")

    override suspend fun personalBest(exerciseId: String): PersonalBest =
        get(PersonalBest.serializer(), "api", "exercises", exerciseId, "personal-best")

    override suspend fun exerciseProgression(exerciseId: String): Progression? =
        call(Route("GET", path("api", "exercises", exerciseId, "progression"))) {
            try {
                decode(ExerciseProgression.serializer(), it).suggestion
            } catch (ignored: SerializationException) {
                // A suggestion kind newer than this build: no prefill, the sets stay as they are.
                null
            }
        }

    override suspend fun muscleVolume(weeks: Int): MuscleVolume =
        call(Route("GET", path("api", "stats", "muscles"), listOf("weeks" to weeks.toString()))) {
            decode(MuscleVolume.serializer(), it)
        }

    override suspend fun exerciseSettings(exerciseId: String): ExerciseSettings =
        get(ExerciseSettings.serializer(), "api", "exercises", exerciseId, "settings")

    override suspend fun putExerciseSettings(
        exerciseId: String,
        settings: List<ExerciseSetting>,
    ): ExerciseSettings {
        val body = JsonObject(mapOf("settings" to encode(ListSerializer(ExerciseSetting.serializer()), settings)))
        return call(Route("PUT", path("api", "exercises", exerciseId, "settings"), body = body)) {
            decode(ExerciseSettings.serializer(), it)
        }
    }

    override suspend fun tokens(): List<ApiTokenInfo> =
        call(Route("GET", path("api", "tokens"))) { decode(TokenList.serializer(), it).tokens }

    override suspend fun revokeToken(id: String) = delete("api", "tokens", id)

    /** The export document as the server sent it, for the share sheet. */
    override suspend fun exportJson(): String = call(Route("GET", path("api", "export"))) { it.body }

    override suspend fun deleteAccount(email: String) =
        call(Route("DELETE", path("api", "account"), body = buildJsonObject { put("email", email) })) { }

    override suspend fun entitlement(): Entitlement = get(Entitlement.serializer(), "api", "entitlement")

    override suspend fun redeemCode(code: String): CodeRedemption =
        call(Route("POST", path("api", "codes", "redeem"), body = buildJsonObject { put("code", code) })) {
            decode(CodeRedemption.serializer(), it)
        }

    /** ADR-023: the handoff code is the credential, so this call sends no bearer. */
    override suspend fun exchangeHandoff(
        code: String,
        deviceName: String,
    ): IssuedToken {
        val body =
            buildJsonObject {
                put("code", code)
                put("device_name", deviceName)
            }
        return call(Route("POST", path("auth", "app", "exchange"), body = body, bearer = false)) {
            decode(IssuedToken.serializer(), it)
        }
    }

    override suspend fun stravaConnection(): StravaConnection =
        get(
            StravaConnection.serializer(),
            "api",
            "strava",
            "connection",
        )

    override suspend fun stravaPreview(request: StravaPreviewRequest): StravaPreview {
        val route =
            Route(
                "POST",
                path("api", "strava", "preview"),
                body = encode(StravaPreviewRequest.serializer(), request),
            )
        return call(route) { decode(StravaPreviewResponse.serializer(), it).preview }
    }

    override suspend fun stravaExport(request: StravaExportRequest): StravaExportRecord {
        val route =
            Route(
                "POST",
                path("api", "strava", "exports"),
                body = encode(StravaExportRequest.serializer(), request),
            )
        return call(route) { decode(StravaExportResponse.serializer(), it).record }
    }

    override suspend fun stravaExportRecord(sessionId: String): StravaExportRecord? =
        try {
            get(StravaExportResponse.serializer(), "api", "strava", "exports", sessionId).record
        } catch (notFound: ApiFailure.NotFound) {
            // A 404 means "no export yet"; anything else stays an error.
            if (notFound.body.code == ErrorCode.NotFound) null else throw notFound
        }

    override suspend fun disconnectStrava() = delete("api", "strava", "connection")

    private suspend fun <T> get(
        serializer: KSerializer<T>,
        vararg segments: String,
    ): T = call(Route("GET", segments.toList())) { decode(serializer, it) }

    private suspend fun delete(vararg segments: String) = call(Route("DELETE", segments.toList())) { }

    /** A create route: `200` with `X-Idempotent-Replay: true` is the existing row, not a new one. */
    private suspend fun <T> create(
        serializer: KSerializer<T>,
        segments: List<String>,
        body: JsonElement,
    ): Idempotent<T> = call(Route("POST", segments, body = body)) { Idempotent(decode(serializer, it), it.replayed) }

    /**
     * The one place a request is built, sent, and mapped. Non-2xx is an [ApiFailure] from [failure];
     * a transport failure is [ApiFailure.Network]. [read] sees only 2xx, or a 404 when [Route.notFoundIsEmpty].
     */
    private suspend fun <T> call(
        route: Route,
        read: (Reply) -> T,
    ): T {
        val request = request(route, JSON)
        val transport = if (route.path == COACH_MESSAGES) coachClient else client
        val reply = send(request, transport)
        val empty = route.notFoundIsEmpty && reply.status == HTTP_NOT_FOUND
        if (reply.status in HTTP_OK_RANGE || empty) return read(reply)
        val failure = failure(reply.status, errorBody(reply.body), reply.retryAfter)
        if (failure is ApiFailure.ClientOutdated) onOutdated(failure)
        throw failure
    }

    private suspend fun request(
        route: Route,
        accept: String,
    ): Request {
        val language = locale()
        val bearer = if (route.bearer) token() ?: throw ApiFailure.Unauthorized(null) else null
        val url =
            base
                .newBuilder()
                .apply {
                    route.path.forEach(::addPathSegment)
                    route.query.forEach { (name, value) -> addQueryParameter(name, value) }
                }.build()
        val body = route.body?.let { MakarraJson.encodeToString(JsonElement.serializer(), it) }
        return Request
            .Builder()
            .url(url)
            .header("Accept", accept)
            .header("Accept-Language", language)
            .header(CLIENT_HEADER, clientVersion.header)
            .apply { if (bearer != null) header("Authorization", "Bearer $bearer") }
            .method(route.method, body?.toRequestBody(JSON_TYPE))
            .build()
    }

    /** Runs the blocking OkHttp call on [Dispatchers.IO]. A transport failure is [ApiFailure.Network]. */
    private suspend fun send(
        request: Request,
        transport: OkHttpClient,
    ): Reply =
        try {
            withContext(Dispatchers.IO) {
                transport.newCall(request).execute().use { response ->
                    Reply(
                        status = response.code,
                        body = response.body.string(),
                        replayed = response.header(REPLAY_HEADER) == "true",
                        retryAfter = response.header("Retry-After"),
                    )
                }
            }
        } catch (transport: IOException) {
            throw ApiFailure.Network(transport)
        }

    /**
     * #149 step 4. The typed failures need an [ErrorBody]; without a JSON one (a proxy page) the
     * status stays [ApiFailure.Http]. `Retry-After` counts only as whole seconds.
     */
    private fun failure(
        status: Int,
        error: ErrorBody?,
        retryAfter: String?,
    ): ApiFailure =
        when (status) {
            HTTP_UNAUTHORIZED -> ApiFailure.Unauthorized(error)
            HTTP_UNAVAILABLE -> ApiFailure.Unavailable(retryAfter?.trim()?.toIntOrNull())
            HTTP_BAD_REQUEST -> error?.let(ApiFailure::Validation)
            HTTP_FORBIDDEN -> error?.takeIf { it.code == ErrorCode.Forbidden }?.let(ApiFailure::Forbidden)
            HTTP_NOT_FOUND -> error?.let(ApiFailure::NotFound)
            HTTP_CONFLICT -> error?.let(ApiFailure::Conflict)
            HTTP_UPGRADE_REQUIRED -> error?.let(ApiFailure::ClientOutdated)
            else -> null
        } ?: ApiFailure.Http(status, error)

    private fun errorBody(body: String): ErrorBody? =
        try {
            MakarraJson.decodeFromString(ErrorBody.serializer(), body)
        } catch (ignored: SerializationException) {
            // Not an ErrorBody (an empty body, a proxy page): the status alone decides.
            null
        }

    private fun <T> decode(
        serializer: KSerializer<T>,
        reply: Reply,
    ): T = MakarraJson.decodeFromString(serializer, reply.body)

    private fun <T> encode(
        serializer: KSerializer<T>,
        value: T,
    ): JsonElement = MakarraJson.encodeToJsonElement(serializer, value)

    /** `POST /api/sessions` takes one object with `type` beside the fields. */
    private fun <T> tagged(
        type: String,
        serializer: KSerializer<T>,
        value: T,
    ): JsonElement = JsonObject(mapOf("type" to JsonPrimitive(type)) + encode(serializer, value).jsonObject)

    private fun <T> wireName(
        serializer: KSerializer<T>,
        value: T,
    ): String = encode(serializer, value).jsonPrimitive.content

    private fun path(vararg segments: String): List<String> = segments.toList()

    /**
     * The strict create and patch schemas (src/exercise-schemas.ts): `kind` only on create, `muscles` and
     * `measure` only for strength, a blank note as null.
     */
    private fun OwnExerciseWrite.toJson(withKind: Boolean): JsonObject =
        buildJsonObject {
            put("name", name.trim())
            when (val chosen = kind) {
                is OwnExerciseKind.Strength -> {
                    if (withKind) put("kind", "strength")
                    put(
                        "muscles",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("muscle", wireName(Muscle.serializer(), chosen.primary))
                                    put("role", wireName(MuscleRole.serializer(), MuscleRole.Primary))
                                },
                            )
                        },
                    )
                    put("measure", wireName(ExerciseMeasure.serializer(), chosen.measure))
                }
                OwnExerciseKind.Cardio -> if (withKind) put("kind", "cardio")
            }
            put("equipment", equipment?.let { wireName(ExerciseEquipment.serializer(), it) })
            put("notes", notes?.trim()?.takeIf(String::isNotEmpty))
        }

    /** Exercise and program reads send the language as `locale` too (PLAN.md section 6). */
    private fun localeQuery(locale: String): List<Pair<String, String>> = listOf("locale" to locale)

    /** `gym=active` when a gym is active; omitted otherwise so old lists stay whole. */
    private fun gymQuery(gym: String?): List<Pair<String, String>> = listOfNotNull(gym?.let { "gym" to it })

    private class Route(
        val method: String,
        val path: List<String>,
        val query: List<Pair<String, String>> = emptyList(),
        val body: JsonElement? = null,
        val bearer: Boolean = true,
        val notFoundIsEmpty: Boolean = false,
    )

    private class Reply(
        val status: Int,
        val body: String,
        val replayed: Boolean,
        val retryAfter: String?,
    )

    private companion object {
        const val JSON = "application/json"
        const val EVENT_STREAM = "text/event-stream"
        val JSON_TYPE = "$JSON; charset=utf-8".toMediaType()
        const val REPLAY_HEADER = "X-Idempotent-Replay"
        const val CLIENT_HEADER = "X-Makarra-Client"
        val SESSIONS = listOf("api", "sessions")
        val COACH_MESSAGES = listOf("api", "coach", "messages")
        const val COACH_SECONDS = 55L
        val HTTP_OK_RANGE = 200..299
        const val HTTP_NO_CONTENT = 204
        const val HTTP_BAD_REQUEST = 400
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        const val HTTP_NOT_FOUND = 404
        const val HTTP_CONFLICT = 409
        const val HTTP_UPGRADE_REQUIRED = 426
        const val HTTP_UNAVAILABLE = 503
    }
}

@Serializable
private data class PlanEditingResponse(
    @SerialName("plan_editing") val planEditing: PlanEditing,
)

@Serializable
private data class SeriesPreviewResponse(
    val preview: SeriesPreview,
)

@Serializable
private data class SeriesApplyResponse(
    val applied: SeriesApplied,
)
