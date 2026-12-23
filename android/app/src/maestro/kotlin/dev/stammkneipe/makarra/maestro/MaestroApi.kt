package dev.stammkneipe.makarra.maestro

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ApiTokenInfo
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.CodeRedemption
import dev.stammkneipe.makarra.model.Entitlement
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseHistory
import dev.stammkneipe.makarra.model.ExercisePatch
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.model.ExerciseSettings
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.GymWrite
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.IssuedToken
import dev.stammkneipe.makarra.model.LatestBodyweight
import dev.stammkneipe.makarra.model.Measurement
import dev.stammkneipe.makarra.model.MeasurementTrend
import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.NewMeasurement
import dev.stammkneipe.makarra.model.NewProgramRun
import dev.stammkneipe.makarra.model.NewStrengthSession
import dev.stammkneipe.makarra.model.NextProgramWorkout
import dev.stammkneipe.makarra.model.PersonalBest
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanEditing
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.ProfilePatch
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramEquipment
import dev.stammkneipe.makarra.model.ProgramExperience
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ProgramRunStatus
import dev.stammkneipe.makarra.model.Progression
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SessionProposalEntry
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.StravaConnection
import dev.stammkneipe.makarra.model.StravaExportRecord
import dev.stammkneipe.makarra.model.StravaExportRequest
import dev.stammkneipe.makarra.model.StravaExportStatus
import dev.stammkneipe.makarra.model.StravaPreview
import dev.stammkneipe.makarra.model.StravaPreviewIssue
import dev.stammkneipe.makarra.model.StravaPreviewRequest
import dev.stammkneipe.makarra.model.StravaPreviewStart
import dev.stammkneipe.makarra.model.StravaPreviewStatus
import dev.stammkneipe.makarra.model.StravaPreviewSummary
import dev.stammkneipe.makarra.model.StravaStartInput
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateWrite
import dev.stammkneipe.makarra.model.TrendPoint
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.network.AiHistory
import dev.stammkneipe.makarra.network.AiReceipt
import dev.stammkneipe.makarra.network.AiReply
import dev.stammkneipe.makarra.network.AiStatus
import dev.stammkneipe.makarra.network.AppApi
import dev.stammkneipe.makarra.network.CoachEvent
import dev.stammkneipe.makarra.network.CoachStep
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.io.IOException
import java.lang.reflect.Proxy
import java.time.LocalDateTime
import java.time.ZoneOffset

private const val MAX_UTC_OFFSET_SECONDS = 18 * 3600

private val unsupported: AppApi =
    // SAFETY: the proxy is created for exactly AppApi, so the cast cannot fail.
    Proxy.newProxyInstance(AppApi::class.java.classLoader, arrayOf(AppApi::class.java)) { proxy, method, _ ->
        when (method.name) {
            "toString" -> "MaestroApi.unsupported"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> false
            else -> error("maestro: fake API has no answer for ${method.name}")
        }
    } as AppApi

/**
 * In-process [AppApi] for the isolated Maestro harness. It answers from [fixture] and keeps writes in
 * memory; no socket, token, health store or production data is touched. `offline = true` makes every
 * call fail with [ApiFailure.Network] like an unreachable Worker. Methods a screen needs are implemented
 * here; anything else fails loudly so a new area extends the fake instead of silently returning empty.
 */
class MaestroApi(
    private val fixture: MaestroFixture,
) : AppApi by unsupported {
    private var sequence = 0

    private class SeedElement : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<SeedElement>
    }

    private suspend fun checkOnline() {
        if (fixture.offline && currentCoroutineContext()[SeedElement] == null) {
            throw ApiFailure.Network(IOException("maestro offline"))
        }
    }

    /** Lets the harness prefill the in-memory mirror from the fixture even when the scene is offline. */
    suspend fun <T> seed(block: suspend () -> T): T = withContext(SeedElement()) { block() }

    private fun notFound(): Nothing = throw ApiFailure.Http(404, ErrorBody(ErrorCode.NotFound, "maestro: not found", null))

    private fun nextId(prefix: String): String {
        val taken = existingIds()
        var id: String
        do {
            sequence += 1
            id = "$prefix-$sequence"
        } while (id in taken)
        return id
    }

    private fun existingIds(): Set<String> =
        buildSet {
            addAll(fixture.exercises.map { it.id })
            addAll(fixture.gyms.map { it.id })
            addAll(fixture.plans.map { it.id })
            addAll(fixture.templates.map { it.id })
            addAll(fixture.endurancePlans.map { it.id })
            addAll(fixture.bodyweight.map { it.id })
            addAll(fixture.sessions.map { it.id })
            addAll(fixture.measurements.map { it.id })
            addAll(fixture.tokens.map { it.id })
            fixture.draft?.let { add(it.clientRequestId) }
        }

    override suspend fun profile(): Profile {
        checkOnline()
        return fixture.profile
    }

    override suspend fun updateProfile(patch: ProfilePatch): Profile {
        checkOnline()
        fixture.profile =
            fixture.profile.copy(
                displayName = patch.displayName ?: fixture.profile.displayName,
                heightCm = patch.heightCm ?: fixture.profile.heightCm,
                weeklyStrengthTarget = patch.weeklyStrengthTarget ?: fixture.profile.weeklyStrengthTarget,
                barWeightKg = patch.barWeightKg ?: fixture.profile.barWeightKg,
                enabledPlatesKg = patch.enabledPlatesKg ?: fixture.profile.enabledPlatesKg,
                plateColors = patch.plateColors ?: fixture.profile.plateColors,
                limitedJoints = patch.limitedJoints ?: fixture.profile.limitedJoints,
            )
        return fixture.profile
    }

    override suspend fun exercises(
        locale: String,
        includeArchived: Boolean,
        gym: String?,
    ): List<Exercise> {
        checkOnline()
        return fixture.exercises.filter { includeArchived || it.archivedAt == null }
    }

    override suspend fun similarExercises(
        id: String,
        gym: String?,
    ): List<Exercise> {
        checkOnline()
        return fixture.exercises.filter { it.id != id }.take(3)
    }

    override suspend fun sessionProposal(
        muscles: List<dev.stammkneipe.makarra.model.Muscle>,
        limit: Int,
    ): List<SessionProposalEntry> {
        checkOnline()
        return fixture.exercises
            .filter { exercise -> exercise.muscles.any { it.muscle in muscles } || exercise.muscleGroup in muscles.map { it.wire } }
            .take(limit)
            .map { SessionProposalEntry(it, it.muscles.map { muscle -> muscle.muscle }) }
    }

    override suspend fun gyms(): List<Gym> {
        checkOnline()
        return fixture.gyms.toList()
    }

    override suspend fun createGym(body: GymWrite): Gym {
        checkOnline()
        val gym =
            Gym(
                id = nextId("gym"),
                name = body.name,
                equipment = body.equipment ?: emptyList(),
                active = false,
                createdAt = "2026-12-08T10:00:00Z",
            )
        fixture.gyms += gym
        return gym
    }

    override suspend fun updateGym(
        id: String,
        body: GymWrite,
    ): Gym {
        checkOnline()
        val current = fixture.gyms.firstOrNull { it.id == id } ?: notFound()
        val updated = current.copy(name = body.name, equipment = body.equipment ?: current.equipment)
        fixture.gyms = fixture.gyms.map { if (it.id == id) updated else it }.toMutableList()
        return updated
    }

    override suspend fun deleteGym(id: String) {
        checkOnline()
        fixture.gyms.removeAll { it.id == id }
    }

    override suspend fun activateGym(id: String): Gym {
        checkOnline()
        val target = fixture.gyms.firstOrNull { it.id == id } ?: notFound()
        fixture.gyms = fixture.gyms.map { it.copy(active = it.id == id) }.toMutableList()
        return target.copy(active = true)
    }

    override suspend fun clearActiveGym() {
        checkOnline()
        fixture.gyms = fixture.gyms.map { it.copy(active = false) }.toMutableList()
    }

    override suspend fun exercise(
        id: String,
        locale: String,
    ): Exercise {
        checkOnline()
        return fixture.exercises.firstOrNull { it.id == id } ?: notFound()
    }

    override suspend fun createExercise(body: dev.stammkneipe.makarra.model.OwnExerciseWrite): Exercise {
        checkOnline()
        val strength = body.kind as? dev.stammkneipe.makarra.model.OwnExerciseKind.Strength
        val created =
            Exercise(
                id = nextId("own"),
                userId = "maestro-user",
                name = body.name,
                muscleGroup = strength?.primary?.wire ?: "cardio",
                kind =
                    if (strength !=
                        null
                    ) {
                        dev.stammkneipe.makarra.model.ExerciseKind.Strength
                    } else {
                        dev.stammkneipe.makarra.model.ExerciseKind.Cardio
                    },
                videoUrl = null,
                nameDe = body.name,
                instructions = emptyList(),
                instructionsDe = emptyList(),
                displayName = body.name,
                displayInstructions = emptyList(),
                imageCount = 0,
                createdAt = "2026-12-08T10:00:00Z",
                muscles =
                    strength?.let {
                        listOf(
                            dev.stammkneipe.makarra.model
                                .ExerciseMuscle(it.primary, dev.stammkneipe.makarra.model.MuscleRole.Primary),
                        )
                    }
                        ?: emptyList(),
                equipment = body.equipment,
                notes = body.notes,
                archivedAt = null,
                measure = strength?.measure ?: dev.stammkneipe.makarra.model.ExerciseMeasure.Reps,
            )
        fixture.exercises += created
        return created
    }

    override suspend fun updateExercise(
        id: String,
        patch: ExercisePatch,
    ): Exercise {
        checkOnline()
        val current = fixture.exercises.firstOrNull { it.id == id } ?: notFound()
        val updated =
            when (patch) {
                is ExercisePatch.Details ->
                    current.copy(
                        name = patch.write.name,
                        displayName = patch.write.name,
                        notes = patch.write.notes,
                        equipment = patch.write.equipment,
                    )
                is ExercisePatch.Archived ->
                    current.copy(archivedAt = if (patch.archived) "2026-12-08T18:00:00Z" else null)
            }
        fixture.exercises = fixture.exercises.map { if (it.id == id) updated else it }.toMutableList()
        return updated
    }

    override suspend fun sessions(
        type: WorkoutType?,
        includeSwim: Boolean,
        limit: Int,
        before: String?,
    ): List<Session> {
        checkOnline()
        return fixture.sessions
            .filter { type == null || it.type == type }
            .filter { includeSwim || it.type != WorkoutType.Swim }
            .filter { before == null || it.performedOn.iso < before }
            .sortedByDescending { it.performedOn.iso }
            .take(limit)
    }

    override suspend fun createStrength(body: NewStrengthSession): Idempotent<StrengthSession> {
        checkOnline()
        val existing =
            fixture.sessions.filterIsInstance<Session.Strength>().firstOrNull { it.session.clientRequestId == body.clientRequestId }
        if (existing != null) return Idempotent(existing.session, replayed = true)
        val exercises =
            body.exercises.mapIndexed { index, exercise ->
                val entry = fixture.exercises.firstOrNull { it.id == exercise.exerciseId }
                SessionExercise(
                    id = "${exercise.exerciseId}-${index + 1}",
                    exerciseId = exercise.exerciseId,
                    exerciseName = entry?.name ?: exercise.exerciseId,
                    exerciseNameDe = entry?.nameDe,
                    exerciseDisplayName = entry?.displayName ?: exercise.exerciseId,
                    exerciseMeasure = entry?.measure ?: dev.stammkneipe.makarra.model.ExerciseMeasure.Reps,
                    position = index,
                    notes = exercise.notes,
                    superset = exercise.superset,
                    warmupSets =
                        exercise.warmupSets.mapIndexed {
                            setIndex,
                            set,
                            ->
                            setEntry("w-${index + 1}-${setIndex + 1}", setIndex + 1, set, warmup = true)
                        },
                    sets =
                        exercise.sets.mapIndexed {
                            setIndex,
                            set,
                            ->
                            setEntry("s-${index + 1}-${setIndex + 1}", setIndex + 1, set, warmup = false)
                        },
                    exerciseEquipment = entry?.equipment,
                )
            }
        val session =
            StrengthSession(
                id = nextId("session"),
                clientRequestId = body.clientRequestId,
                performedOn = body.performedOn,
                notes = body.notes,
                exercises = exercises,
                createdAt = "2026-12-08T18:00:00Z",
                updatedAt = "2026-12-08T18:00:00Z",
            )
        fixture.sessions += Session.Strength(session)
        return Idempotent(session, replayed = false)
    }

    private fun setEntry(
        id: String,
        number: Int,
        set: dev.stammkneipe.makarra.model.NewSet,
        warmup: Boolean,
    ): SetEntry =
        SetEntry(
            id = id,
            setNumber = number,
            reps = set.reps,
            weightKg = set.weightKg,
            durationS = set.durationS,
            distanceM = set.distanceM,
            level = set.level,
            warmup = warmup,
            setType = set.setType,
            rpe = set.rpe,
            rir = set.rir,
        )

    override suspend fun createBike(body: NewBikeSession): Idempotent<dev.stammkneipe.makarra.model.BikeSession> {
        checkOnline()
        val session =
            dev.stammkneipe.makarra.model.BikeSession(
                id = nextId("bike"),
                clientRequestId = body.clientRequestId,
                performedOn = body.performedOn,
                notes = body.notes,
                durationMin = body.durationMin,
                distanceKm = body.distanceKm,
                kcal = body.kcal,
                createdAt = "2026-12-08T18:00:00Z",
                updatedAt = "2026-12-08T18:00:00Z",
            )
        fixture.sessions += Session.Bike(session)
        return Idempotent(session, replayed = false)
    }

    override suspend fun deleteSession(id: String) {
        checkOnline()
        fixture.sessions.removeAll { it.id == id }
    }

    override suspend fun session(id: String): Session {
        checkOnline()
        return fixture.sessions.firstOrNull { it.id == id } ?: notFound()
    }

    override suspend fun plans(
        from: dev.stammkneipe.makarra.model.CalendarDate,
        to: dev.stammkneipe.makarra.model.CalendarDate,
    ): List<Plan> {
        checkOnline()
        return fixture.plans.filter { it.plannedOn.iso in from.iso..to.iso }
    }

    override suspend fun endurancePlans(
        from: dev.stammkneipe.makarra.model.CalendarDate,
        to: dev.stammkneipe.makarra.model.CalendarDate,
    ): List<dev.stammkneipe.makarra.model.EndurancePlan> {
        checkOnline()
        return fixture.endurancePlans.filter { it.plannedOn.iso in from.iso..to.iso }
    }

    override suspend fun updatePlanStatus(
        id: String,
        status: PlanStatus,
        sessionId: String?,
        swappedExerciseIds: List<String>,
    ): Plan {
        checkOnline()
        val current = fixture.plans.firstOrNull { it.id == id } ?: notFound()
        val updated = current.copy(status = status, sessionId = sessionId ?: current.sessionId)
        fixture.plans = fixture.plans.map { if (it.id == id) updated else it }.toMutableList()
        return updated
    }

    override suspend fun movePlan(
        id: String,
        plannedOn: dev.stammkneipe.makarra.model.CalendarDate,
        expectedUpdatedAt: String?,
    ): Plan {
        checkOnline()
        val current = fixture.plans.firstOrNull { it.id == id } ?: notFound()
        val updated = current.copy(plannedOn = plannedOn)
        fixture.plans = fixture.plans.map { if (it.id == id) updated else it }.toMutableList()
        return updated
    }

    override suspend fun planEditing(): PlanEditing? {
        checkOnline()
        return PlanEditing(editExercises = true)
    }

    override suspend fun startPlan(id: String): Plan {
        checkOnline()
        val current = fixture.plans.firstOrNull { it.id == id } ?: notFound()
        val updated = current.copy(startedAt = "2026-12-08T18:00:00Z")
        fixture.plans = fixture.plans.map { if (it.id == id) updated else it }.toMutableList()
        return updated
    }

    override suspend fun cancelPlan(
        id: String,
        expectedStartedAt: String?,
    ): Plan {
        checkOnline()
        val current = fixture.plans.firstOrNull { it.id == id } ?: notFound()
        val updated = current.copy(startedAt = null)
        fixture.plans = fixture.plans.map { if (it.id == id) updated else it }.toMutableList()
        return updated
    }

    override suspend fun deletePlan(id: String) {
        checkOnline()
        fixture.plans.removeAll { it.id == id }
    }

    override suspend fun templates(): List<Template> {
        checkOnline()
        return fixture.templates.toList()
    }

    override suspend fun updateTemplate(
        id: String,
        body: TemplateWrite,
    ): Template {
        checkOnline()
        val current = fixture.templates.firstOrNull { it.id == id } ?: notFound()
        val updated =
            current.copy(
                title = body.title,
                notes = body.notes,
                weekdays = body.weekdays,
                weights = body.weights,
                paused = body.paused,
                exercises = body.exercises,
            )
        fixture.templates = fixture.templates.map { if (it.id == id) updated else it }.toMutableList()
        return updated
    }

    override suspend fun deleteTemplate(id: String) {
        checkOnline()
        fixture.templates.removeAll { it.id == id }
    }

    override suspend fun programs(locale: String): List<Program> {
        checkOnline()
        return (fixture.programs.ifEmpty { builtinPrograms() })
    }

    override suspend fun program(
        id: String,
        locale: String,
    ): Program {
        checkOnline()
        return (fixture.programs.ifEmpty { builtinPrograms() }).firstOrNull { it.id == id }
            ?: throw ApiFailure.Http(404, ErrorBody(ErrorCode.NotFound, "maestro: unknown program $id", null))
    }

    override suspend fun currentProgramRun(): ProgramRun? {
        checkOnline()
        return fixture.programRun
    }

    override suspend fun startProgramRun(body: NewProgramRun): Idempotent<ProgramRun> {
        checkOnline()
        fixture.programRun?.takeIf { it.clientRequestId == body.clientRequestId }?.let {
            return Idempotent(it, replayed = true)
        }
        val program = (fixture.programs.ifEmpty { builtinPrograms() }).firstOrNull { it.id == body.programId }
        val weeks = program?.weeks ?: 8
        val perWeek = program?.sessionsPerWeek ?: body.weekdays.size.coerceAtLeast(1)
        val run =
            ProgramRun(
                id = nextId("run"),
                clientRequestId = body.clientRequestId,
                programId = body.programId,
                title = program?.displayTitle ?: body.programId,
                status = ProgramRunStatus.Active,
                weekdays = body.weekdays,
                progressive = body.progressive,
                sessionsPerWeek = perWeek,
                weeks = weeks,
                deloadWeek = program?.deloadWeek,
                sessionsDone = 0,
                sessionsTotal = weeks * perWeek,
                startedOn = CalendarDate("2026-12-08"),
                finishedOn = null,
                next = NextProgramWorkout(1, 1, "A1", false, null, null),
                workouts = emptyList(),
                exercises = emptyList(),
                summary = null,
                createdAt = "2026-12-08T00:00:00Z",
                updatedAt = "2026-12-08T00:00:00Z",
            )
        fixture.programRun = run
        return Idempotent(run, replayed = false)
    }

    override suspend fun bodyweight(): List<Bodyweight> {
        checkOnline()
        return fixture.bodyweight.sortedByDescending { it.measuredOn.iso }
    }

    override suspend fun createBodyweight(body: NewBodyweight): Bodyweight {
        checkOnline()
        val created = Bodyweight(nextId("bw"), body.measuredOn, body.weightKg, body.notes, "2026-12-08T10:00:00Z")
        fixture.bodyweight += created
        refreshBodyweightDerived()
        return created
    }

    override suspend fun updateBodyweight(
        id: String,
        body: NewBodyweight,
    ): Bodyweight {
        checkOnline()
        val current = fixture.bodyweight.firstOrNull { it.id == id } ?: notFound()
        val updated = current.copy(measuredOn = body.measuredOn, weightKg = body.weightKg, notes = body.notes)
        fixture.bodyweight = fixture.bodyweight.map { if (it.id == id) updated else it }.toMutableList()
        refreshBodyweightDerived()
        return updated
    }

    override suspend fun updateBodyweightWeight(
        id: String,
        weightKg: Double,
    ): Bodyweight {
        checkOnline()
        val current = fixture.bodyweight.firstOrNull { it.id == id } ?: notFound()
        val updated = current.copy(weightKg = weightKg)
        fixture.bodyweight = fixture.bodyweight.map { if (it.id == id) updated else it }.toMutableList()
        refreshBodyweightDerived()
        return updated
    }

    override suspend fun deleteBodyweight(id: String) {
        checkOnline()
        fixture.bodyweight.removeAll { it.id == id }
        refreshBodyweightDerived()
    }

    /** Recompute the server-side trend and profile latest after a bodyweight write, like the Worker. */
    private fun refreshBodyweightDerived() {
        val points =
            fixture.bodyweight
                .sortedBy { it.measuredOn.iso }
                .map { TrendPoint(it.id, it.measuredOn, it.weightKg, it.notes) }
        val latest = points.lastOrNull()
        val previous = points.getOrNull(points.size - 2)
        val first = points.firstOrNull()
        val slope =
            if (first != null && points.map { it.measuredOn.iso }.distinct().size >= 2) {
                val firstDate = java.time.LocalDate.parse(first.measuredOn.iso)
                val days =
                    points.map {
                        java.time.temporal.ChronoUnit.DAYS
                            .between(firstDate, java.time.LocalDate.parse(it.measuredOn.iso))
                            .toDouble()
                    }
                val meanDay = days.average()
                val meanWeight = points.map { it.weightKg }.average()
                var covariance = 0.0
                var variance = 0.0
                points.forEachIndexed { index, point ->
                    val deviation = days[index] - meanDay
                    covariance += deviation * (point.weightKg - meanWeight)
                    variance += deviation * deviation
                }
                if (variance == 0.0) null else Math.round(covariance / variance * 7 * 1000) / 1000.0
            } else {
                null
            }
        fixture.trend =
            fixture.trend.copy(
                points = points,
                latest = latest,
                deltaKg = if (latest != null && previous != null) latest.weightKg - previous.weightKg else null,
                windowDeltaKg = if (latest != null && first != null) latest.weightKg - first.weightKg else null,
                slopeKgPerWeek = slope,
            )
        fixture.profile =
            fixture.profile.copy(
                latestBodyweight = latest?.let { LatestBodyweight(it.measuredOn, it.weightKg) },
            )
    }

    override suspend fun trend(weeks: Int): TrendResponse {
        checkOnline()
        return fixture.trend
    }

    override suspend fun weeks(weeks: Int): WeeksResponse {
        checkOnline()
        return fixture.weeks
    }

    override suspend fun progression(): dev.stammkneipe.makarra.model.ProgressionOverview {
        checkOnline()
        return fixture.progression
    }

    override suspend fun history(exerciseId: String): ExerciseHistory {
        checkOnline()
        val entry = fixture.exercises.firstOrNull { it.id == exerciseId } ?: notFound()
        return ExerciseHistory(entry, emptyList())
    }

    override suspend fun personalBest(exerciseId: String): PersonalBest {
        checkOnline()
        return PersonalBest(exerciseId, null, null, null, null, null)
    }

    override suspend fun exerciseProgression(exerciseId: String): Progression? {
        checkOnline()
        return null
    }

    override suspend fun muscleVolume(weeks: Int): dev.stammkneipe.makarra.model.MuscleVolume {
        checkOnline()
        return fixture.muscleVolume
    }

    override suspend fun exerciseSettings(exerciseId: String): ExerciseSettings {
        checkOnline()
        return ExerciseSettings(exerciseId, emptyList(), null)
    }

    override suspend fun putExerciseSettings(
        exerciseId: String,
        settings: List<ExerciseSetting>,
    ): ExerciseSettings {
        checkOnline()
        return ExerciseSettings(exerciseId, settings, "2026-12-08T18:00:00Z")
    }

    override suspend fun tokens(): List<ApiTokenInfo> {
        checkOnline()
        return fixture.tokens.toList()
    }

    override suspend fun revokeToken(id: String) {
        checkOnline()
        fixture.tokens = fixture.tokens.map { if (it.id == id) it.copy(revokedAt = "2026-12-08T18:00:00Z") else it }.toMutableList()
    }

    override suspend fun exportJson(): String {
        checkOnline()
        return """{"user":{"id":"maestro"},"sessions":[]}"""
    }

    override suspend fun deleteAccount(email: String) {
        checkOnline()
    }

    override suspend fun entitlement(): Entitlement {
        checkOnline()
        return fixture.entitlement
    }

    override suspend fun redeemCode(code: String): CodeRedemption {
        checkOnline()
        throw ApiFailure.Http(400, ErrorBody(ErrorCode.Validation, "maestro: unknown code", null))
    }

    override suspend fun exchangeHandoff(
        code: String,
        deviceName: String,
    ): IssuedToken {
        checkOnline()
        return IssuedToken("stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11))
    }

    override suspend fun stravaConnection(): StravaConnection {
        checkOnline()
        return fixture.strava
    }

    override suspend fun stravaPreview(request: StravaPreviewRequest): StravaPreview {
        checkOnline()
        requireStrava()
        return stravaPreviewFor(request.sessionId, request.start, request.elapsedS)
    }

    override suspend fun stravaExport(request: StravaExportRequest): StravaExportRecord {
        checkOnline()
        requireStrava()
        if (!fixture.strava.connected) {
            throw ApiFailure.Conflict(ErrorBody(ErrorCode.Conflict, "Connect Strava first.", null))
        }
        val existing = fixture.stravaExports.firstOrNull { it.sessionId == request.sessionId }
        if (existing != null) {
            if (existing.status == StravaExportStatus.Sent) return existing
            throw ApiFailure.Conflict(
                ErrorBody(ErrorCode.Conflict, "This session already has an export. Check Strava before sending again.", null),
            )
        }
        val preview = stravaPreviewFor(request.sessionId, request.start, request.elapsedS)
        val summary = preview.summary
        if (preview.status != StravaPreviewStatus.Ready || summary == null) {
            throw ApiFailure.Validation(ErrorBody(ErrorCode.Validation, "The export is not ready.", null))
        }
        val record =
            StravaExportRecord(
                id = "strava-export-${request.sessionId}",
                sessionId = request.sessionId,
                sportType = summary.sport,
                visibility = request.visibility,
                status = StravaExportStatus.Sent,
                stravaActivityId = "maestro-activity-${request.sessionId}",
                createdAt = "2026-12-08T10:00:00Z",
                updatedAt = "2026-12-08T10:00:00Z",
            )
        fixture.stravaExports += record
        return record
    }

    override suspend fun stravaExportRecord(sessionId: String): StravaExportRecord? {
        checkOnline()
        requireStrava()
        return fixture.stravaExports.firstOrNull { it.sessionId == sessionId }
    }

    override suspend fun disconnectStrava() {
        checkOnline()
        requireStrava()
        fixture.strava = fixture.strava.copy(connected = false)
    }

    private fun requireStrava() {
        if (!fixture.strava.enabled) {
            throw ApiFailure.NotFound(ErrorBody(ErrorCode.NotFound, "No such route.", null))
        }
    }

    private fun stravaPreviewFor(
        sessionId: String,
        start: StravaStartInput?,
        elapsedS: Int?,
    ): StravaPreview {
        val session = fixture.sessions.firstOrNull { it.id == sessionId } ?: notFound()
        if (start == null || elapsedS == null) {
            val missing = listOfNotNull("start".takeIf { start == null }, "elapsed_s".takeIf { elapsedS == null })
            return StravaPreview(status = StravaPreviewStatus.Incomplete, missing = missing)
        }
        val issues = mutableListOf<StravaPreviewIssue>()
        val parsed = runCatching { LocalDateTime.parse(start.local) }.getOrNull()
        if (parsed == null) issues += StravaPreviewIssue("start", "invalid_local")
        val offsetS = start.utcOffsetS
        if (offsetS == null || offsetS !in -MAX_UTC_OFFSET_SECONDS..MAX_UTC_OFFSET_SECONDS) {
            issues += StravaPreviewIssue("start", "invalid_offset")
        }
        if (parsed != null && start.local.take(10) != session.performedOn.iso) {
            issues += StravaPreviewIssue("start", "not_performed_on")
        }
        if (elapsedS <= 0) issues += StravaPreviewIssue("elapsed_s", "not_positive")
        if (issues.isNotEmpty() || parsed == null || offsetS == null) {
            return StravaPreview(status = StravaPreviewStatus.Invalid, issues = issues)
        }
        val offset = ZoneOffset.ofTotalSeconds(offsetS)
        val startView = StravaPreviewStart(start.local, offsetS, parsed.toInstant(offset).toString())
        val summary =
            when (session) {
                is Session.Strength ->
                    StravaPreviewSummary("WeightTraining", "Krafttraining", startView, elapsedS)
                is Session.Bike ->
                    StravaPreviewSummary("Ride", "Rad", startView, elapsedS, session.session.distanceKm?.let { it * 1000.0 })
                is Session.Swim ->
                    StravaPreviewSummary("Swim", "Schwimmen", startView, elapsedS, session.session.distanceM?.toDouble())
            }
        return StravaPreview(status = StravaPreviewStatus.Ready, summary = summary)
    }

    override suspend fun measurements(
        kind: String?,
        limit: Int?,
    ): List<Measurement> {
        checkOnline()
        return fixture.measurements.filter { kind == null || it.kind == kind }.take(limit ?: Int.MAX_VALUE)
    }

    override suspend fun createMeasurement(body: NewMeasurement): Measurement {
        checkOnline()
        val created = Measurement(nextId("measure"), body.measuredOn, body.kind, body.valueCm, body.notes, "2026-12-08T10:00:00Z")
        fixture.measurements += created
        return created
    }

    override suspend fun updateMeasurement(
        id: String,
        body: NewMeasurement,
    ): Measurement {
        checkOnline()
        val current = fixture.measurements.firstOrNull { it.id == id } ?: notFound()
        val updated = current.copy(measuredOn = body.measuredOn, kind = body.kind, valueCm = body.valueCm, notes = body.notes)
        fixture.measurements = fixture.measurements.map { if (it.id == id) updated else it }.toMutableList()
        return updated
    }

    override suspend fun deleteMeasurement(id: String) {
        checkOnline()
        fixture.measurements.removeAll { it.id == id }
    }

    override suspend fun measurementTrend(
        kind: String,
        weeks: Int,
    ): MeasurementTrend {
        checkOnline()
        val points =
            fixture.measurements
                .filter { it.kind == kind }
                .map {
                    dev.stammkneipe.makarra.model
                        .MeasurementTrendPoint(it.id, it.measuredOn, it.valueCm, it.notes)
                }
        return MeasurementTrend(
            kind,
            dev.stammkneipe.makarra.model
                .CalendarDate("2026-10-20"),
            dev.stammkneipe.makarra.model
                .CalendarDate("2026-12-08"),
            points,
            points.lastOrNull(),
            null,
            null,
            null,
        )
    }

    override suspend fun aiStatus(): AiStatus {
        checkOnline()
        if (!fixture.coachAvailable) return AiStatus(available = false, consent = false, provider = null)
        return AiStatus(available = true, consent = fixture.coachConsented, provider = COACH_PROVIDER)
    }

    override suspend fun aiHistory(): AiHistory {
        checkOnline()
        return AiHistory(emptyList())
    }

    override suspend fun aiClear(revoke: Boolean) {
        checkOnline()
        fixture.coachConsented = false
        fixture.kickoffCount = 0
        fixture.programRun = null
    }

    override suspend fun aiConsent(provider: dev.stammkneipe.makarra.network.AiProvider): AiReceipt {
        checkOnline()
        fixture.coachConsented = true
        return AiReceipt(ok = true)
    }

    override suspend fun aiSend(
        text: String,
        answers: dev.stammkneipe.makarra.network.AiAnswers?,
        kickoff: Boolean,
    ): AiReply {
        checkOnline()
        return answer(kickoff)
    }

    override fun aiStream(
        text: String,
        answers: dev.stammkneipe.makarra.network.AiAnswers?,
        kickoff: Boolean,
    ): Flow<dev.stammkneipe.makarra.network.CoachEvent> {
        if (fixture.offline) throw ApiFailure.Network(IOException("maestro offline"))
        if (kickoff) {
            // The intro sends the kickoff only after consent; a kickoff before consent is a client bug.
            check(fixture.coachConsented) { "maestro: kickoff before consent" }
            fixture.kickoffCount += 1
        }
        val reply = answer(kickoff)
        return flowOf(
            CoachEvent.Status(CoachStep.Thinking),
            CoachEvent.Delta(reply.text),
            CoachEvent.Done(reply),
        )
    }

    override suspend fun aiDecision(
        card: dev.stammkneipe.makarra.network.AiCard,
        accept: Boolean,
    ): AiReceipt {
        checkOnline()
        if (accept && card.kind == "start") fixture.programRun = startedRun()
        return AiReceipt(ok = true)
    }

    /** The kickoff opener asks for frequency, goal and equipment; a follow-up proposes the start card. */
    private fun answer(kickoff: Boolean): AiReply =
        if (kickoff) {
            AiReply("Wie oft willst du pro Woche trainieren, was ist dein Ziel und wo trainierst du?", null)
        } else {
            val card =
                dev.stammkneipe.makarra.network.AiCard(
                    kind = "start",
                    summary = "Ganzkörper Einsteiger · 2× pro Woche",
                    destructive = false,
                    token = "coach-start",
                    title = null,
                )
            AiReply("Passend dazu schlage ich Ganzkörper Einsteiger vor.", card)
        }

    /** The built-in programs the self path can suggest; the default picks the full-body beginner 2×. */
    private fun builtinPrograms(): List<Program> =
        listOf(
            builtinProgram("ganzkoerper-einsteiger-2", "Ganzkörper Einsteiger", 2, ProgramEquipment.Gym),
            builtinProgram("ganzkoerper-einsteiger-3", "Ganzkörper Einsteiger", 3, ProgramEquipment.Gym),
            builtinProgram("zuhause-ganzkoerper-2", "Zuhause Ganzkörper 2×", 2, ProgramEquipment.Home),
        )

    private fun builtinProgram(
        id: String,
        title: String,
        sessionsPerWeek: Int,
        equipment: ProgramEquipment,
    ): Program =
        Program(
            id = id,
            builtin = true,
            clientRequestId = null,
            title = title,
            description = null,
            experience = ProgramExperience.Beginner,
            equipment = equipment,
            sessionsPerWeek = sessionsPerWeek,
            weeks = 8,
            deloadWeek = null,
            deloadLoadPercent = 70.0,
            displayTitle = title,
            displayDescription = "Zwei Ganzkörper-Einheiten pro Woche für den Einstieg.",
            nextProgramId = null,
            workouts = emptyList(),
            createdAt = "2026-12-01T00:00:00Z",
            updatedAt = "2026-12-01T00:00:00Z",
        )

    /** The active run the Heute/Plan tab shows after a coach "Diesen Plan starten". */
    private fun startedRun(): ProgramRun =
        ProgramRun(
            id = "run-coach",
            clientRequestId = null,
            programId = "ganzkoerper-einsteiger-2",
            title = "Ganzkörper Einsteiger",
            status = ProgramRunStatus.Active,
            weekdays = listOf(1, 4),
            progressive = true,
            sessionsPerWeek = 2,
            weeks = 8,
            deloadWeek = null,
            sessionsDone = 0,
            sessionsTotal = 16,
            startedOn = CalendarDate("2026-12-08"),
            finishedOn = null,
            next = NextProgramWorkout(1, 1, "A1", false, null, null),
            workouts = emptyList(),
            exercises = emptyList(),
            summary = null,
            createdAt = "2026-12-08T00:00:00Z",
            updatedAt = "2026-12-08T00:00:00Z",
        )

    private companion object {
        val COACH_PROVIDER =
            dev.stammkneipe.makarra.network.AiProvider(
                id = "https://ai-gateway.vercel.sh/v1",
                name = "Vercel",
                region = "US",
                privacy = "https://example.invalid",
                zdr = true,
            )
    }

    override suspend fun createPlan(body: dev.stammkneipe.makarra.model.NewPlan): Idempotent<Plan> {
        checkOnline()
        fixture.plans.firstOrNull { it.clientRequestId == body.clientRequestId }?.let {
            return Idempotent(it, replayed = true)
        }
        val plan = newPlanFrom(body, nextId("plan"))
        fixture.plans += plan
        return Idempotent(plan, replayed = false)
    }

    override suspend fun createTemplate(body: TemplateWrite): Idempotent<Template> {
        checkOnline()
        fixture.templates.firstOrNull { it.clientRequestId == body.clientRequestId }?.let {
            return Idempotent(it, replayed = true)
        }
        val template = newTemplateFrom(body, nextId("tpl"))
        fixture.templates += template
        return Idempotent(template, replayed = false)
    }

    override suspend fun editPlanExercises(
        id: String,
        exercises: List<dev.stammkneipe.makarra.model.TemplateExercise>,
        expectedUpdatedAt: String?,
    ): Plan {
        checkOnline()
        val current = fixture.plans.firstOrNull { it.id == id } ?: notFound()
        val updated =
            current.copy(
                exercises = exercises.mapToPlanExercises("$id-edit"),
                updatedAt = "2026-12-08T18:00:01Z",
                editedAt = "2026-12-08T18:00:01Z",
            )
        fixture.plans = fixture.plans.map { if (it.id == id) updated else it }.toMutableList()
        return updated
    }

    override suspend fun readyWorkouts(
        locale: String,
        gym: String?,
    ): List<dev.stammkneipe.makarra.model.ReadyWorkout> {
        checkOnline()
        return emptyList()
    }
}
