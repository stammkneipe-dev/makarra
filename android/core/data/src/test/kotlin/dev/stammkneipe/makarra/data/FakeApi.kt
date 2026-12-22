package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.ApiTokenInfo
import dev.stammkneipe.makarra.model.BikeSession
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.CodeRedemption
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.Entitlement
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseHistory
import dev.stammkneipe.makarra.model.ExercisePatch
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.model.ExerciseSettings
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.GymWrite
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.IssuedToken
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.MuscleVolume
import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.NewPlan
import dev.stammkneipe.makarra.model.NewProgram
import dev.stammkneipe.makarra.model.NewProgramRun
import dev.stammkneipe.makarra.model.NewSessionExercise
import dev.stammkneipe.makarra.model.NewSet
import dev.stammkneipe.makarra.model.NewStrengthSession
import dev.stammkneipe.makarra.model.NewSwimSession
import dev.stammkneipe.makarra.model.OwnExerciseWrite
import dev.stammkneipe.makarra.model.PersonalBest
import dev.stammkneipe.makarra.model.Plan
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
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionChange
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SessionProposalEntry
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetPatch
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.SwimSession
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateWrite
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutType

/**
 * A hand-written [MakarraApi]. Each call is recorded in [calls] by route name. A test sets the replies it
 * needs; a write answers from [writeReply], keyed by route name, which may throw an `ApiFailure`.
 * A route a test does not set fails the test.
 */
internal class FakeApi : MakarraApi {
    val calls = mutableListOf<String>()
    var locales = mutableListOf<String>()

    var exercisesReply: () -> List<Exercise> = { unexpected("exercises") }
    var similarExercisesReply: (String) -> List<Exercise> = { unexpected("similarExercises") }
    var sessionProposalReply: (List<Muscle>) -> List<SessionProposalEntry> = { unexpected("sessionProposal") }
    var sessionsReply: () -> List<Session> = { unexpected("sessions") }
    var plansReply: () -> List<Plan> = { unexpected("plans") }
    var endurancePlansReply: () -> List<EndurancePlan> = { unexpected("endurancePlans") }
    var templatesReply: () -> List<Template> = { unexpected("templates") }
    var profileReply: () -> Profile = { unexpected("profile") }
    var bodyweightReply: () -> List<Bodyweight> = { unexpected("bodyweight") }

    var strengthReply: (NewStrengthSession) -> Idempotent<StrengthSession> = { unexpected("createStrength") }
    var bikeReply: (NewBikeSession) -> Idempotent<BikeSession> = { unexpected("createBike") }
    var swimReply: (NewSwimSession) -> Idempotent<SwimSession> = { unexpected("createSwim") }
    var planStatusReply: (String) -> Plan = { unexpected("updatePlanStatus") }
    var createBodyweightReply: (NewBodyweight) -> Bodyweight = { unexpected("createBodyweight") }
    var updateBodyweightReply: (String) -> Bodyweight = { unexpected("updateBodyweight") }
    var updateTemplateReply: (String) -> Template = { unexpected("updateTemplate") }

    /** Runs before every write; a test throws an `ApiFailure` here to fail one route. */
    var beforeWrite: (route: String) -> Unit = {}

    private fun record(route: String) {
        calls += route
    }

    private fun write(route: String) {
        record(route)
        beforeWrite(route)
    }

    override suspend fun exercises(
        locale: String,
        includeArchived: Boolean,
        gym: String?,
    ): List<Exercise> {
        record("exercises" + (gym?.let { " gym=$it" } ?: ""))
        locales += locale
        return exercisesReply()
    }

    override suspend fun similarExercises(
        id: String,
        gym: String?,
    ): List<Exercise> {
        record("similarExercises $id" + (gym?.let { " gym=$it" } ?: ""))
        return similarExercisesReply(id)
    }

    override suspend fun sessionProposal(
        muscles: List<Muscle>,
        limit: Int,
    ): List<SessionProposalEntry> {
        record("sessionProposal " + muscles.joinToString(",") + " limit=" + limit)
        return sessionProposalReply(muscles)
    }

    var gymsReply: () -> List<Gym> = { unexpected("gyms") }

    override suspend fun gyms(): List<Gym> {
        record("gyms")
        return gymsReply()
    }

    override suspend fun createGym(body: GymWrite): Gym = unexpected("createGym")

    override suspend fun updateGym(
        id: String,
        body: GymWrite,
    ): Gym = unexpected("updateGym")

    override suspend fun deleteGym(id: String) = unexpected("deleteGym")

    override suspend fun activateGym(id: String): Gym = unexpected("activateGym")

    override suspend fun clearActiveGym() = unexpected("clearActiveGym")

    override suspend fun sessions(
        type: WorkoutType?,
        includeSwim: Boolean,
        limit: Int,
        before: String?,
    ): List<Session> {
        record("sessions type=$type includeSwim=$includeSwim limit=$limit before=$before")
        return sessionsReply()
    }

    override suspend fun plans(
        from: CalendarDate,
        to: CalendarDate,
    ): List<Plan> {
        record("plans ${from.iso}..${to.iso}")
        return plansReply()
    }

    override suspend fun endurancePlans(
        from: CalendarDate,
        to: CalendarDate,
    ): List<EndurancePlan> {
        record("endurancePlans ${from.iso}..${to.iso}")
        return endurancePlansReply()
    }

    override suspend fun templates(): List<Template> {
        record("templates")
        return templatesReply()
    }

    override suspend fun profile(): Profile {
        record("profile")
        return profileReply()
    }

    override suspend fun bodyweight(): List<Bodyweight> {
        record("bodyweight")
        return bodyweightReply()
    }

    override suspend fun createStrength(body: NewStrengthSession): Idempotent<StrengthSession> {
        write("createStrength ${body.clientRequestId}")
        return strengthReply(body)
    }

    override suspend fun createBike(body: NewBikeSession): Idempotent<BikeSession> {
        write("createBike ${body.clientRequestId}")
        return bikeReply(body)
    }

    override suspend fun createSwim(body: NewSwimSession): Idempotent<SwimSession> {
        write("createSwim ${body.clientRequestId}")
        return swimReply(body)
    }

    override suspend fun deleteSession(id: String) = write("deleteSession $id")

    override suspend fun session(id: String): Session = unexpected("session")

    var sessionReply: (String) -> Session = { unexpected("updateSession") }

    override suspend fun updateSession(
        id: String,
        change: SessionChange,
    ): Session {
        write("updateSession $id ${change::class.simpleName}")
        return sessionReply(id)
    }

    override suspend fun addSessionExercise(
        sessionId: String,
        body: NewSessionExercise,
    ): SessionExercise = unexpected("addSessionExercise")

    override suspend fun deleteSessionExercise(id: String) = write("deleteSessionExercise $id")

    override suspend fun addSet(
        entryId: String,
        set: NewSet,
        warmup: Boolean,
    ): SetEntry = unexpected("addSet")

    var setReply: (String) -> SetEntry = { unexpected("updateSet") }

    override suspend fun updateSet(
        id: String,
        patch: SetPatch,
    ): SetEntry {
        write("updateSet $id")
        return setReply(id)
    }

    override suspend fun deleteSet(id: String) = write("deleteSet $id")

    override suspend fun updatePlanStatus(
        id: String,
        status: PlanStatus,
        sessionId: String?,
        swappedExerciseIds: List<String>,
    ): Plan {
        write("updatePlanStatus $id $status $sessionId")
        return planStatusReply(id)
    }

    var movePlanReply: (String, CalendarDate) -> Plan = { _, _ -> unexpected("movePlan") }

    override suspend fun movePlan(
        id: String,
        plannedOn: CalendarDate,
        expectedUpdatedAt: String?,
    ): Plan {
        write("movePlan $id ${plannedOn.iso}")
        return movePlanReply(id, plannedOn)
    }

    override suspend fun editPlanExercises(
        id: String,
        exercises: List<dev.stammkneipe.makarra.model.TemplateExercise>,
        expectedUpdatedAt: String?,
    ): Plan = unexpected("editPlanExercises")

    override suspend fun planEditing(): dev.stammkneipe.makarra.model.PlanEditing? = unexpected("planEditing")

    override suspend fun startPlan(id: String): Plan = unexpected("startPlan")

    var cancelPlanReply: (String) -> Plan = { unexpected("cancelPlan") }

    override suspend fun cancelPlan(
        id: String,
        expectedStartedAt: String?,
    ): Plan {
        write("cancelPlan $id")
        return cancelPlanReply(id)
    }

    override suspend fun previewPlanSeries(
        body: dev.stammkneipe.makarra.model.PlanSeriesPreviewRequest,
    ): dev.stammkneipe.makarra.model.SeriesPreview = unexpected("previewPlanSeries")

    override suspend fun applyPlanSeries(
        body: dev.stammkneipe.makarra.model.PlanSeriesApplyRequest,
    ): dev.stammkneipe.makarra.model.SeriesApplied = unexpected("applyPlanSeries")

    override suspend fun createBodyweight(body: NewBodyweight): Bodyweight {
        write("createBodyweight ${body.measuredOn.iso}")
        return createBodyweightReply(body)
    }

    override suspend fun updateBodyweight(
        id: String,
        body: NewBodyweight,
    ): Bodyweight {
        write("updateBodyweight $id")
        return updateBodyweightReply(id)
    }

    override suspend fun updateBodyweightWeight(
        id: String,
        weightKg: Double,
    ): Bodyweight {
        write("updateBodyweightWeight $id")
        return updateBodyweightReply(id)
    }

    override suspend fun deleteBodyweight(id: String) = write("deleteBodyweight $id")

    override suspend fun updateTemplate(
        id: String,
        body: TemplateWrite,
    ): Template {
        write("updateTemplate $id ${body.title}")
        return updateTemplateReply(id)
    }

    override suspend fun updateProfile(patch: ProfilePatch): Profile = unexpected("updateProfile")

    override suspend fun exercise(
        id: String,
        locale: String,
    ): Exercise = unexpected("exercise")

    override suspend fun createExercise(body: OwnExerciseWrite): Exercise = unexpected("createExercise")

    override suspend fun updateExercise(
        id: String,
        patch: ExercisePatch,
    ): Exercise = unexpected("updateExercise")

    override suspend fun deletePlan(id: String) {
        write("deletePlan $id")
    }

    var createPlanReply: (NewPlan) -> Idempotent<Plan> = { unexpected("createPlan") }

    override suspend fun createPlan(body: NewPlan): Idempotent<Plan> {
        write("createPlan ${body.clientRequestId}")
        return createPlanReply(body)
    }

    override suspend fun createTemplate(body: TemplateWrite): Idempotent<Template> = unexpected("createTemplate")

    override suspend fun deleteTemplate(id: String) = write("deleteTemplate $id")

    override suspend fun templateFromSession(
        sessionId: String,
        title: String,
    ): Template = unexpected("templateFromSession")

    override suspend fun programs(locale: String): List<Program> = unexpected("programs")

    override suspend fun readyWorkouts(
        locale: String,
        gym: String?,
    ): List<ReadyWorkout> = unexpected("readyWorkouts")

    override suspend fun planReadyWorkout(
        id: String,
        body: ReadyWorkoutPlan,
    ): Idempotent<Plan> = unexpected("planReadyWorkout")

    override suspend fun program(
        id: String,
        locale: String,
    ): Program = unexpected("program")

    override suspend fun updateProgram(
        id: String,
        patch: ProgramPatch,
    ): Program = unexpected("updateProgram")

    override suspend fun currentProgramRun(): ProgramRun? = unexpected("currentProgramRun")

    override suspend fun startProgramRun(body: NewProgramRun): Idempotent<ProgramRun> = unexpected("startProgramRun")

    override suspend fun createProgram(body: NewProgram): Idempotent<Program> = unexpected("createProgram")

    override suspend fun deleteProgram(id: String) = unexpected("deleteProgram")

    override suspend fun repeatProgramRun(body: RepeatProgramRun): Idempotent<ProgramRun> {
        unexpected("repeatProgramRun")
    }

    override suspend fun updateProgramRun(
        id: String,
        patch: ProgramRunPatch,
    ): ProgramRun = unexpected("updateProgramRun")

    override suspend fun nextProgramPlan(runId: String): Plan = unexpected("nextProgramPlan")

    override suspend fun trend(weeks: Int): TrendResponse = unexpected("trend")

    override suspend fun weeks(weeks: Int): WeeksResponse = unexpected("weeks")

    override suspend fun progression(): ProgressionOverview = unexpected("progression")

    override suspend fun history(exerciseId: String): ExerciseHistory = unexpected("history")

    override suspend fun personalBest(exerciseId: String): PersonalBest = unexpected("personalBest")

    override suspend fun exerciseProgression(exerciseId: String): Progression? = unexpected("exerciseProgression")

    override suspend fun muscleVolume(weeks: Int): MuscleVolume = unexpected("muscleVolume")

    override suspend fun exerciseSettings(exerciseId: String): ExerciseSettings = unexpected("exerciseSettings")

    override suspend fun putExerciseSettings(
        exerciseId: String,
        settings: List<ExerciseSetting>,
    ): ExerciseSettings = unexpected("putExerciseSettings")

    override suspend fun tokens(): List<ApiTokenInfo> = unexpected("tokens")

    override suspend fun revokeToken(id: String) = unexpected("revokeToken")

    override suspend fun exportJson(): String = unexpected("exportJson")

    override suspend fun deleteAccount(email: String) = unexpected("deleteAccount")

    override suspend fun entitlement(): Entitlement = unexpected("entitlement")

    override suspend fun redeemCode(code: String): CodeRedemption = unexpected("redeemCode")

    override suspend fun exchangeHandoff(
        code: String,
        deviceName: String,
    ): IssuedToken = unexpected("exchangeHandoff")

    private fun unexpected(route: String): Nothing = throw AssertionError("unexpected API call $route")
}
