package dev.stammkneipe.makarra.demo

import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.EnduranceBlock
import dev.stammkneipe.makarra.model.EnduranceDiscipline
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.EnduranceRecipe
import dev.stammkneipe.makarra.model.EnduranceStep
import dev.stammkneipe.makarra.model.EnduranceSummary
import dev.stammkneipe.makarra.model.EnduranceTarget
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Measurement
import dev.stammkneipe.makarra.model.MeasurementApi
import dev.stammkneipe.makarra.model.MuscleVolume
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.ParkedEntry
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.ProgressionOverview
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.StravaExportRecord
import dev.stammkneipe.makarra.model.StravaExportStatus
import dev.stammkneipe.makarra.model.StravaPreview
import dev.stammkneipe.makarra.model.StravaPreviewRequest
import dev.stammkneipe.makarra.model.StravaPreviewStart
import dev.stammkneipe.makarra.model.StravaPreviewStatus
import dev.stammkneipe.makarra.model.StravaPreviewSummary
import dev.stammkneipe.makarra.model.StravaVisibility
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.training.EffectHandler
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.PlanningMirror
import dev.stammkneipe.makarra.ui.planning.PlanningQueue
import dev.stammkneipe.makarra.ui.settings.GymStore
import dev.stammkneipe.makarra.ui.settings.ProfileMirror
import dev.stammkneipe.makarra.ui.settings.SettingsDeps
import dev.stammkneipe.makarra.ui.settings.SettingsLocal
import dev.stammkneipe.makarra.ui.settings.WeeklyReminder
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.tracking.TrackingDeps
import dev.stammkneipe.makarra.ui.tracking.TrackingMirror
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel
import java.lang.reflect.Proxy
import java.time.Instant

/** The fixed day the demo screens show. */
val demoToday = CalendarDate("2026-12-14")

private val demoClock: () -> Instant = { Instant.parse("2026-12-14T08:00:00Z") }

/** Two endurance drafts on the demo day, with the T1 totals a real Worker computes. */
val demoEndurancePlans: List<EndurancePlan> =
    listOf(
        EndurancePlan(
            id = "demo-endurance-run",
            plannedOn = demoToday,
            title = "6×400 m mit Trabpause",
            discipline = EnduranceDiscipline.Run,
            recipeVersion = 1,
            recipe =
                EnduranceRecipe(
                    version = 1,
                    discipline = EnduranceDiscipline.Run,
                    blocks =
                        listOf(
                            EnduranceBlock(
                                6,
                                listOf(
                                    EnduranceStep(
                                        role = "work",
                                        distanceM = 400,
                                        target = EnduranceTarget(kind = "pace_km", seconds = 270),
                                    ),
                                    EnduranceStep(
                                        role = "recovery",
                                        distanceM = 200,
                                        target = EnduranceTarget(kind = "pace_km", seconds = 390),
                                    ),
                                ),
                            ),
                        ),
                ),
            revision = 1,
            createdAt = "2026-12-13T10:00:00.000Z",
            updatedAt = "2026-12-13T10:00:00.000Z",
            summary = EnduranceSummary(0, 648, 468, 0, 1_116, 2_400, 3_600),
        ),
        EndurancePlan(
            id = "demo-endurance-bike",
            plannedOn = CalendarDate("2026-12-17"),
            title = "3×10 min bei 90 % FTP",
            discipline = EnduranceDiscipline.Bike,
            recipeVersion = 1,
            recipe =
                EnduranceRecipe(
                    version = 1,
                    discipline = EnduranceDiscipline.Bike,
                    blocks =
                        listOf(
                            EnduranceBlock(
                                3,
                                listOf(
                                    EnduranceStep(
                                        role = "work",
                                        durationS = 600,
                                        target = EnduranceTarget(kind = "ftp_pct", value = 90),
                                    ),
                                    EnduranceStep(
                                        role = "recovery",
                                        durationS = 300,
                                        recoveryKind = "active",
                                        target = EnduranceTarget(kind = "ftp_pct", value = 50),
                                    ),
                                ),
                            ),
                        ),
                ),
            revision = 1,
            createdAt = "2026-12-13T10:00:00.000Z",
            updatedAt = "2026-12-13T10:00:00.000Z",
            summary = EnduranceSummary(0, 1_800, 900, 0, 2_700, null, null),
        ),
    )

private val demoPlans: List<Plan> =
    listOf(
        storePlan(),
        storePlan().copy(id = "demo-thu", plannedOn = CalendarDate("2026-12-17"), title = "Beine B"),
        storePlan().copy(id = "demo-next", plannedOn = CalendarDate("2026-12-24"), title = "Oberkörper B"),
    )

/** One proxy for both server interfaces; only what the demo screens read is answered. */
private val demoTarget: Any =
    Proxy.newProxyInstance(
        MakarraApi::class.java.classLoader,
        arrayOf(MakarraApi::class.java, MeasurementApi::class.java),
    ) { proxy, method, args ->
        when (method.name) {
            "plans" -> {
                val from = dateArg(args?.getOrNull(0))
                val to = dateArg(args?.getOrNull(1))
                if (from == null || to == null) {
                    demoPlans
                } else {
                    demoPlans.filter { it.plannedOn.iso in from.iso..to.iso }
                }
            }
            "endurancePlans" -> demoEndurancePlans
            "templates" -> listOf(storeTemplate())
            "sessions" -> {
                val type = args?.firstOrNull()
                storeHistory().filter { type == null || it.type == type }
            }
            "weeks" -> storeWeeks()
            "progression" -> ProgressionOverview(emptyList())
            "muscleVolume" -> MuscleVolume(emptyList(), emptyList())
            "programs" -> emptyList<dev.stammkneipe.makarra.model.Program>()
            "currentProgramRun" -> null
            "measurements" -> emptyList<Measurement>()
            "toString" -> "DemoApi"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> false
            else -> error("demo: ${method.name} is not available")
        }
    }

// SAFETY: demoTarget implements MakarraApi through its proxy.
val demoApi: MakarraApi = demoTarget as MakarraApi

// SAFETY: the same proxy also implements MeasurementApi.
val demoMeasurements: MeasurementApi = demoTarget as MeasurementApi

private fun dateArg(value: Any?): CalendarDate? =
    when (value) {
        is CalendarDate -> value
        else -> null
    }

private class DemoPlanningMirror : PlanningMirror {
    override suspend fun refreshPlans(
        from: CalendarDate,
        to: CalendarDate,
    ) = Unit

    override suspend fun plans(): List<Plan> = demoPlans

    override suspend fun refreshTemplates() = Unit

    override suspend fun templates() = listOf(storeTemplate())

    override suspend fun refreshEndurance(
        from: CalendarDate,
        to: CalendarDate,
    ) = Unit

    override suspend fun endurancePlans(): List<EndurancePlan> = demoEndurancePlans
}

private class DemoTrackingMirror : TrackingMirror {
    override suspend fun refreshSessions() = Unit

    override suspend fun sessions(): List<Session> =
        listOf(storeSession("demo-1", "2026-12-14", "Oberkörper A"), storeSession("demo-2", "2026-12-11", "Beine B"))

    override suspend fun refreshBodyweight() = Unit

    override suspend fun bodyweight(): List<Bodyweight> = emptyList()
}

/** A queue with no server: writes stay in the process for the length of the demo. */
private class DemoOutbox : Outbox {
    private val rows = mutableListOf<OutboxEntry>()
    private val parkedRows = mutableListOf<ParkedEntry>()

    override suspend fun enqueue(entry: OutboxEntry) {
        rows += entry
    }

    override suspend fun pending(): List<OutboxEntry> = rows.toList()

    override suspend fun markAttempt(
        id: LocalId,
        attempts: Int,
    ) = Unit

    override suspend fun remove(id: LocalId) {
        rows.removeAll { it.id == id }
    }

    override suspend fun park(
        id: LocalId,
        reason: String,
    ) {
        rows.firstOrNull { it.id == id }?.let { parkedRows += ParkedEntry(it, reason) }
        rows.removeAll { it.id == id }
    }

    override suspend fun supersede(
        matches: (OutboxEntry) -> Boolean,
        replacement: OutboxEntry,
    ): Boolean {
        val hit = rows.removeAll(matches)
        rows += replacement
        return hit
    }

    override suspend fun parked(): List<ParkedEntry> = parkedRows.toList()
}

private class DemoDraftStore : DraftStore {
    private var draft: WorkoutDraft? = null

    override suspend fun load(): WorkoutDraft? = draft

    override suspend fun save(draft: WorkoutDraft?) {
        this.draft = draft
    }
}

private class DemoReminder : WeeklyReminder {
    private var on = false

    override suspend fun enabled(): Boolean = on

    override suspend fun setEnabled(on: Boolean) {
        this.on = on
    }

    override suspend fun rememberTarget(target: Int) = Unit

    override suspend fun rememberWeeks(weeks: WeeksResponse) = Unit
}

internal fun demoLiveModel(): LiveWorkoutViewModel =
    LiveWorkoutViewModel(DemoDraftStore(), DefaultWorkoutReducer(), demoClock, EffectHandler.None)

internal fun demoPlanningDeps(): PlanningDeps =
    PlanningDeps(
        demoApi,
        DemoPlanningMirror(),
        PlanningQueue(DemoOutbox(), {}, { block -> block() }),
        demoClock,
        { "en" },
    ) {}

internal fun demoStatsDeps(): StatsDeps = StatsDeps(demoApi, onUnauthorized = {})

internal fun demoTrackingDeps(): TrackingDeps = TrackingDeps(demoApi, DemoTrackingMirror(), DemoOutbox(), {}, demoClock) {}

internal fun demoSettingsDeps(): SettingsDeps {
    val profile =
        Profile(
            displayName = "Alex Beispiel",
            heightCm = 182,
            weeklyStrengthTarget = 3,
            latestBodyweight = null,
        )
    val profiles =
        object : ProfileMirror {
            override suspend fun refresh() = Unit

            override suspend fun profile(): Profile = profile
        }
    return SettingsDeps(
        api = demoApi,
        baseUrl = "https://makarra.stammkneipe.dev",
        profiles = profiles,
        local = SettingsLocal(TrainingPrefs.Defaults, DemoReminder()),
        onSignedOut = {},
        gyms = GymStore(demoApi) {},
    )
}

/** Only the Strava methods the export dialog reads; everything else fails like any missing demo answer. */
val demoStravaApi: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { proxy, method, args ->
        when (method.name) {
            "stravaExportRecord" -> null
            "stravaPreview" -> demoPreview(args?.getOrNull(0) as? StravaPreviewRequest)
            "stravaExport" ->
                StravaExportRecord(
                    id = "demo-strava-1",
                    sessionId = "demo-strava",
                    sportType = "WeightTraining",
                    visibility = StravaVisibility.OnlyMe,
                    status = StravaExportStatus.Sent,
                    stravaActivityId = "21234316",
                    createdAt = "2026-12-14T18:00:00Z",
                    updatedAt = "2026-12-14T18:00:01Z",
                )
            "toString" -> "DemoStravaApi"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> false
            else -> error("demo: " + method.name + " is not available")
        }
    } as MakarraApi

/** Echoes the confirmed values, so the dialog never shows a preview the fields do not support. */
private fun demoPreview(request: StravaPreviewRequest?): StravaPreview {
    val elapsed = request?.elapsedS
    val start = request?.start
    if (elapsed == null || start == null) {
        return StravaPreview(
            status = StravaPreviewStatus.Incomplete,
            missing = listOf("start", "elapsed_s"),
        )
    }
    return StravaPreview(
        status = StravaPreviewStatus.Ready,
        summary =
            StravaPreviewSummary(
                sport = "WeightTraining",
                title = "Krafttraining",
                start = StravaPreviewStart(start.local, start.utcOffsetS ?: 3600, start.local + ":00Z"),
                elapsedS = elapsed,
            ),
    )
}
