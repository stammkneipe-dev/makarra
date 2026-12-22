package dev.stammkneipe.makarra.ui.planning
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.EnduranceBlock
import dev.stammkneipe.makarra.model.EnduranceDiscipline
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.EnduranceRecipe
import dev.stammkneipe.makarra.model.EnduranceStep
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.ErrorDetails
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.NewPlan
import dev.stammkneipe.makarra.model.NewProgram
import dev.stammkneipe.makarra.model.NewProgramRun
import dev.stammkneipe.makarra.model.NextProgramWorkout
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanExercise
import dev.stammkneipe.makarra.model.PlanSeriesApplyRequest
import dev.stammkneipe.makarra.model.PlanSeriesPreviewRequest
import dev.stammkneipe.makarra.model.PlanSet
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramEquipment
import dev.stammkneipe.makarra.model.ProgramExperience
import dev.stammkneipe.makarra.model.ProgramPatch
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ProgramRunPatch
import dev.stammkneipe.makarra.model.ProgramRunStatus
import dev.stammkneipe.makarra.model.ReadyWorkout
import dev.stammkneipe.makarra.model.ReadyWorkoutPlan
import dev.stammkneipe.makarra.model.RepeatProgramRun
import dev.stammkneipe.makarra.model.SeriesApplied
import dev.stammkneipe.makarra.model.SeriesPreview
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateWeights
import dev.stammkneipe.makarra.model.TemplateWrite
import dev.stammkneipe.makarra.model.WorkoutType
import java.lang.reflect.Proxy

/** Every route planning does not use fails the test. */
private val unexpected: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { _, method, _ ->
        throw AssertionError("unexpected API call ${method.name}")
    } as MakarraApi

/** The planning and program routes, recorded in [calls]. A reply may throw an `ApiFailure`. */
internal class PlanningFakeApi : MakarraApi by unexpected {
    val calls = mutableListOf<String>()
    val createdTemplates = mutableListOf<TemplateWrite>()
    val updatedTemplates = mutableListOf<Pair<String, TemplateWrite>>()
    val startedRuns = mutableListOf<NewProgramRun>()
    val statusPatches = mutableListOf<Pair<String, PlanStatus>>()

    var plansReply: () -> List<Plan> = { emptyList() }
    var templatesReply: () -> List<Template> = { emptyList() }
    var createTemplateReply: (TemplateWrite) -> Idempotent<Template> = { Idempotent(template("t1", it.title), false) }
    var updateTemplateReply: (String, TemplateWrite) -> Template = { id, write ->
        template(id, write.title, paused = write.paused, weekdays = write.weekdays)
    }
    var programsReply: () -> List<Program> = { emptyList() }
    var programReply: (String) -> Program = { program(it) }
    var currentRunReply: () -> ProgramRun? = { null }
    var startReply: (NewProgramRun) -> Idempotent<ProgramRun> = { Idempotent(run("r1"), false) }
    var nextPlanReply: (String) -> Plan = { plan("p-next", "2026-12-09") }
    val createdPlans = mutableListOf<NewPlan>()
    var createPlanReply: (NewPlan) -> Idempotent<Plan> = {
        Idempotent(plan("p-new", it.plannedOn.iso, title = it.title), false)
    }
    val createdPrograms = mutableListOf<NewProgram>()
    var createProgramReply: (NewProgram) -> Idempotent<Program> = {
        Idempotent(program("own-new", builtin = false, title = it.title), false)
    }
    var deleteProgramReply: (String) -> Unit = {}
    val runPatches = mutableListOf<Pair<String, ProgramRunPatch>>()
    var updateRunReply: (String, ProgramRunPatch) -> ProgramRun = { id, patch ->
        when (patch) {
            is ProgramRunPatch.ChangeDays -> run(id).copy(weekdays = patch.weekdays)
            is ProgramRunPatch.SetProgressive -> run(id).copy(progressive = patch.progressive)
            ProgramRunPatch.End -> run(id).copy(status = ProgramRunStatus.Ended)
            ProgramRunPatch.Dismiss -> run(id).copy(status = ProgramRunStatus.Completed)
        }
    }
    val repeatedRuns = mutableListOf<RepeatProgramRun>()
    var repeatReply: (RepeatProgramRun) -> Idempotent<ProgramRun> = { Idempotent(run("r-again"), false) }

    override suspend fun plans(
        from: CalendarDate,
        to: CalendarDate,
    ): List<Plan> {
        calls += "plans ${from.iso} ${to.iso}"
        return plansReply()
    }

    var enduranceReply: () -> List<EndurancePlan> = { emptyList() }
    var enduranceCalls = 0

    override suspend fun endurancePlans(
        from: CalendarDate,
        to: CalendarDate,
    ): List<EndurancePlan> {
        enduranceCalls += 1
        return enduranceReply()
    }

    override suspend fun updatePlanStatus(
        id: String,
        status: PlanStatus,
        sessionId: String?,
        swappedExerciseIds: List<String>,
    ): Plan {
        calls += "updatePlanStatus $id"
        statusPatches += id to status
        return plan(id, "2026-12-09", status)
    }

    val movedPlans = mutableListOf<Pair<String, CalendarDate>>()
    var movePlanReply: (String, CalendarDate) -> Plan = { id, day -> plan(id, day.iso) }

    override suspend fun movePlan(
        id: String,
        plannedOn: CalendarDate,
        expectedUpdatedAt: String?,
    ): Plan {
        calls += "movePlan $id ${plannedOn.iso}"
        movedPlans += id to plannedOn
        return movePlanReply(id, plannedOn)
    }

    val editedPlans = mutableListOf<Pair<String, List<dev.stammkneipe.makarra.model.TemplateExercise>>>()
    var editPlanReply: (String, List<TemplateExercise>) -> Plan = { id, _ -> plan(id, "2026-12-09") }

    override suspend fun editPlanExercises(
        id: String,
        exercises: List<TemplateExercise>,
        expectedUpdatedAt: String?,
    ): Plan {
        calls += "editPlanExercises $id"
        editedPlans += id to exercises
        return editPlanReply(id, exercises)
    }

    var planEditingReply: () -> dev.stammkneipe.makarra.model.PlanEditing? = { null }

    override suspend fun planEditing(): dev.stammkneipe.makarra.model.PlanEditing? {
        calls += "planEditing"
        return planEditingReply()
    }

    val started = mutableListOf<String>()
    val cancelled = mutableListOf<String>()

    var planStartReply: (String) -> Plan = { plan(it, "2026-12-09") }
    var planCancelReply: (String) -> Plan = { plan(it, "2026-12-09") }

    override suspend fun startPlan(id: String): Plan {
        started += id
        return planStartReply(id)
    }

    val cancelBindings = mutableListOf<Pair<String, String?>>()

    override suspend fun cancelPlan(
        id: String,
        expectedStartedAt: String?,
    ): Plan {
        cancelled += id
        cancelBindings += id to expectedStartedAt
        return planCancelReply(id)
    }

    val previewRequests = mutableListOf<PlanSeriesPreviewRequest>()
    var previewReply: (PlanSeriesPreviewRequest) -> SeriesPreview = { preview(it) }

    override suspend fun previewPlanSeries(body: PlanSeriesPreviewRequest): SeriesPreview {
        previewRequests += body
        return previewReply(body)
    }

    val applyRequests = mutableListOf<PlanSeriesApplyRequest>()
    var applyReply: (PlanSeriesApplyRequest) -> SeriesApplied = { applied(it) }

    override suspend fun applyPlanSeries(body: PlanSeriesApplyRequest): SeriesApplied {
        applyRequests += body
        return applyReply(body)
    }

    override suspend fun deletePlan(id: String) {
        calls += "deletePlan $id"
    }

    override suspend fun templates(): List<Template> {
        calls += "templates"
        return templatesReply()
    }

    var deleteTemplateReply: (String) -> Unit = {}
    var sessionsReply: () -> List<Session> = { emptyList() }

    override suspend fun deleteTemplate(id: String) {
        calls += "deleteTemplate $id"
        deleteTemplateReply(id)
    }

    override suspend fun sessions(
        type: WorkoutType?,
        includeSwim: Boolean,
        limit: Int,
        before: String?,
    ): List<Session> {
        calls += "sessions type=$type limit=$limit"
        return sessionsReply()
    }

    override suspend fun createTemplate(body: TemplateWrite): Idempotent<Template> {
        calls += "createTemplate"
        createdTemplates += body
        return createTemplateReply(body)
    }

    override suspend fun updateTemplate(
        id: String,
        body: TemplateWrite,
    ): Template {
        calls += "updateTemplate $id"
        updatedTemplates += id to body
        return updateTemplateReply(id, body)
    }

    override suspend fun programs(locale: String): List<Program> {
        calls += "programs $locale"
        return programsReply()
    }

    var readyReply: () -> List<ReadyWorkout> = { emptyList() }
    val plannedReady = mutableListOf<Pair<String, ReadyWorkoutPlan>>()
    var planReadyReply: (String, ReadyWorkoutPlan) -> Idempotent<Plan> = { id, body ->
        Idempotent(plan("p-$id", body.plannedOn.iso), false)
    }

    override suspend fun readyWorkouts(
        locale: String,
        gym: String?,
    ): List<ReadyWorkout> {
        calls += "readyWorkouts $locale" + (gym?.let { " $it" } ?: "")
        return readyReply()
    }

    override suspend fun planReadyWorkout(
        id: String,
        body: ReadyWorkoutPlan,
    ): Idempotent<Plan> {
        plannedReady += id to body
        return planReadyReply(id, body)
    }

    override suspend fun program(
        id: String,
        locale: String,
    ): Program {
        calls += "program $id"
        return programReply(id)
    }

    override suspend fun updateProgram(
        id: String,
        patch: ProgramPatch,
    ): Program {
        calls += "updateProgram $id"
        return program(id, builtin = false, title = patch.title)
    }

    override suspend fun currentProgramRun(): ProgramRun? {
        calls += "currentProgramRun"
        return currentRunReply()
    }

    override suspend fun startProgramRun(body: NewProgramRun): Idempotent<ProgramRun> {
        calls += "startProgramRun"
        startedRuns += body
        return startReply(body)
    }

    override suspend fun nextProgramPlan(runId: String): Plan {
        calls += "nextProgramPlan $runId"
        return nextPlanReply(runId)
    }

    override suspend fun createPlan(body: NewPlan): Idempotent<Plan> {
        calls += "createPlan ${body.plannedOn.iso}"
        createdPlans += body
        return createPlanReply(body)
    }

    override suspend fun createProgram(body: NewProgram): Idempotent<Program> {
        calls += "createProgram"
        createdPrograms += body
        return createProgramReply(body)
    }

    override suspend fun deleteProgram(id: String) {
        calls += "deleteProgram $id"
        deleteProgramReply(id)
    }

    override suspend fun updateProgramRun(
        id: String,
        patch: ProgramRunPatch,
    ): ProgramRun {
        calls += "updateProgramRun $id"
        runPatches += id to patch
        return updateRunReply(id, patch)
    }

    override suspend fun repeatProgramRun(body: RepeatProgramRun): Idempotent<ProgramRun> {
        calls += "repeatProgramRun ${body.repeatOf}"
        repeatedRuns += body
        return repeatReply(body)
    }
}

/** [PlanningMirror] in memory: a refresh reads [api] and replaces the rows; a failed read leaves them. */
internal class PlanningFakeMirror(
    private val api: MakarraApi,
) : PlanningMirror {
    var plans: List<Plan> = emptyList()
    var templates: List<Template> = emptyList()
    var endurance: List<EndurancePlan> = emptyList()

    override suspend fun refreshPlans(
        from: CalendarDate,
        to: CalendarDate,
    ) {
        plans = api.plans(from, to)
    }

    override suspend fun plans(): List<Plan> = plans

    override suspend fun refreshTemplates() {
        templates = api.templates()
    }

    override suspend fun templates(): List<Template> = templates

    override suspend fun refreshEndurance(
        from: CalendarDate,
        to: CalendarDate,
    ) {
        endurance = api.endurancePlans(from, to)
    }

    override suspend fun endurancePlans(): List<EndurancePlan> = endurance
}

internal fun conflict(
    message: String,
    reason: String,
    id: String? = null,
) = ApiFailure.Conflict(ErrorBody(ErrorCode.Conflict, message, ErrorDetails(id = id, reason = reason)))

/**
 * A [PlanningQueue] for tests. [exclusive] is the no-op unless a test passes the real flusher lock;
 * [flush] stays last so a trailing lambda keeps meaning the flush.
 */
internal fun planningQueue(
    outbox: Outbox,
    exclusive: suspend (suspend () -> Unit) -> Unit = { it() },
    flush: suspend () -> Unit = {},
) = PlanningQueue(outbox, flush, exclusive)

internal fun endurancePlan(
    id: String,
    iso: String,
): EndurancePlan =
    EndurancePlan(
        id = id,
        plannedOn = CalendarDate(iso),
        title = "Lauf",
        discipline = EnduranceDiscipline.Run,
        recipeVersion = 1,
        recipe =
            EnduranceRecipe(
                version = 1,
                discipline = EnduranceDiscipline.Run,
                blocks = listOf(EnduranceBlock(1, listOf(EnduranceStep(role = "work", durationS = 600)))),
            ),
        revision = 1,
        createdAt = "2026-12-08T00:00:00Z",
        updatedAt = "2026-12-08T00:00:00Z",
    )

internal fun plan(
    id: String,
    on: String,
    status: PlanStatus = PlanStatus.Planned,
    title: String = "Push",
    programRunId: String? = null,
) = Plan(
    id = id,
    clientRequestId = null,
    plannedOn = CalendarDate(on),
    title = title,
    notes = null,
    status = status,
    sessionId = null,
    exercises =
        listOf(
            PlanExercise(
                id = "pe-$id",
                exerciseId = "bench",
                exerciseName = "Bench press",
                exerciseNameDe = "Bankdrücken",
                exerciseDisplayName = "Bankdrücken",
                position = 0,
                notes = null,
                superset = null,
                warmupSets = emptyList(),
                sets = listOf(PlanSet("ps-$id", 1, 8, 60.0, 120, null, null, null, false)),
            ),
        ),
    createdAt = "2026-12-01T00:00:00Z",
    updatedAt = "2026-12-01T00:00:00Z",
    programRunId = programRunId,
)

internal fun template(
    id: String,
    title: String,
    paused: Boolean = false,
    weekdays: List<Int> = emptyList(),
    clientRequestId: String? = "app-$id",
) = Template(
    id = id,
    clientRequestId = clientRequestId,
    title = title,
    notes = null,
    weekdays = weekdays,
    weights = TemplateWeights.Progressive,
    paused = paused,
    exercises = emptyList(),
    createdAt = "2026-12-01T00:00:00Z",
    updatedAt = "2026-12-01T00:00:00Z",
)

internal fun program(
    id: String,
    builtin: Boolean = true,
    title: String = "GZCLP",
    equipment: ProgramEquipment = ProgramEquipment.Gym,
) = Program(
    id = id,
    builtin = builtin,
    clientRequestId = null,
    title = title,
    description = null,
    experience = ProgramExperience.Beginner,
    equipment = equipment,
    sessionsPerWeek = 3,
    weeks = 12,
    deloadWeek = null,
    deloadLoadPercent = 70.0,
    displayTitle = title,
    displayDescription = "Drei Einheiten pro Woche.",
    nextProgramId = null,
    workouts = emptyList(),
    createdAt = "2026-12-01T00:00:00Z",
    updatedAt = "2026-12-01T00:00:00Z",
)

internal fun run(
    id: String,
    next: NextProgramWorkout? = NextProgramWorkout(5, 2, "A2", false, null, null),
) = ProgramRun(
    id = id,
    clientRequestId = "app-r",
    programId = "gzclp",
    title = "GZCLP",
    status = ProgramRunStatus.Active,
    weekdays = listOf(1, 3, 5),
    progressive = true,
    sessionsPerWeek = 3,
    weeks = 12,
    deloadWeek = null,
    sessionsDone = 4,
    sessionsTotal = 36,
    startedOn = CalendarDate("2026-11-30"),
    finishedOn = null,
    next = next,
    workouts = emptyList(),
    exercises = emptyList(),
    summary = null,
    createdAt = "2026-11-30T00:00:00Z",
    updatedAt = "2026-12-07T00:00:00Z",
)

internal fun sourceInfo(
    source: dev.stammkneipe.makarra.model.SeriesSource,
    title: String = "GZCLP",
): dev.stammkneipe.makarra.model.SeriesSourceInfo =
    when (source) {
        is dev.stammkneipe.makarra.model.SeriesSource.Routine ->
            dev.stammkneipe.makarra.model
                .SeriesSourceInfo("routine", templateId = source.templateId, title = title)
        is dev.stammkneipe.makarra.model.SeriesSource.Program ->
            dev.stammkneipe.makarra.model
                .SeriesSourceInfo("program", programRunId = source.programRunId, title = title)
    }

internal fun preview(
    request: dev.stammkneipe.makarra.model.PlanSeriesPreviewRequest,
    revision: String = "rev-1",
    entries: List<dev.stammkneipe.makarra.model.SeriesEntry> = emptyList(),
    conflicts: List<dev.stammkneipe.makarra.model.SeriesConflict> = emptyList(),
): dev.stammkneipe.makarra.model.SeriesPreview =
    dev.stammkneipe.makarra.model.SeriesPreview(
        source = sourceInfo(request.source),
        change = request.change,
        revision = revision,
        today = CalendarDate("2026-12-09"),
        entries = entries,
        conflicts = conflicts,
    )

internal fun applied(request: PlanSeriesApplyRequest): SeriesApplied =
    dev.stammkneipe.makarra.model.SeriesApplied(
        source = sourceInfo(request.preview.source),
        change = request.preview.change,
        revision = request.revision,
    )
