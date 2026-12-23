package dev.stammkneipe.makarra.maestro

import android.content.Context
import dev.stammkneipe.makarra.model.ApiTokenInfo
import dev.stammkneipe.makarra.model.BikeSession
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.EnduranceBlock
import dev.stammkneipe.makarra.model.EnduranceDiscipline
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.EnduranceRecipe
import dev.stammkneipe.makarra.model.EnduranceStep
import dev.stammkneipe.makarra.model.EnduranceSummary
import dev.stammkneipe.makarra.model.EnduranceTarget
import dev.stammkneipe.makarra.model.Entitlement
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExerciseMuscle
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.LatestBodyweight
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.Measurement
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.MuscleRole
import dev.stammkneipe.makarra.model.MuscleSummary
import dev.stammkneipe.makarra.model.MuscleVolume
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanExercise
import dev.stammkneipe.makarra.model.PlanSet
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ProgressionOverview
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.StravaConnection
import dev.stammkneipe.makarra.model.StravaExportRecord
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateWeights
import dev.stammkneipe.makarra.model.TrendPoint
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutDraft
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate

/** Scene overrides read from `assets/<scene>/scene.json`; omitted fields keep the deterministic baseline. */
data class MaestroSceneFile(
    val offline: Boolean? = null,
    val profile: Profile? = null,
    val exercises: List<Exercise>? = null,
    val gyms: List<Gym>? = null,
    val plans: List<Plan>? = null,
    val templates: List<Template>? = null,
    val endurancePlans: List<EndurancePlan>? = null,
    val bodyweight: List<Bodyweight>? = null,
    val sessions: List<Session>? = null,
    val measurements: List<Measurement>? = null,
    val weeks: WeeksResponse? = null,
    val trend: TrendResponse? = null,
    val progression: ProgressionOverview? = null,
    val muscleVolume: MuscleVolume? = null,
    val tokens: List<ApiTokenInfo>? = null,
    val entitlement: Entitlement? = null,
    val draft: SceneDraft? = null,
    val equipment: HomeEquipment? = null,
    val strava: StravaConnection? = null,
    val stravaExports: List<StravaExportRecord>? = null,
)

/** The small draft fixture a live-workout scene can declare without writing WorkoutDraft JSON by hand. */
data class SceneDraft(
    val title: String = "Maestro-Training",
    val performedOn: String = "2026-12-08",
    val exercises: List<SceneDraftExercise> = listOf(SceneDraftExercise()),
)

data class SceneDraftExercise(
    val id: String = "ex-bench",
    val exerciseId: String = "bench-press",
    val name: String = "Bankdrücken",
    val measure: ExerciseMeasure = ExerciseMeasure.Reps,
    val equipment: ExerciseEquipment? = ExerciseEquipment.Barbell,
    val sets: List<SceneDraftSet> = listOf(SceneDraftSet()),
)

data class SceneDraftSet(
    val id: String = "set-1",
    val reps: Int = 8,
    val weightKg: Double? = 60.0,
    val done: Boolean = false,
    val warmup: Boolean = false,
)

/** Mutable in-process fixture state; the fake API reads and updates it, the scene file seeds it. */
class MaestroFixture(
    var offline: Boolean,
    var profile: Profile,
    var exercises: MutableList<Exercise>,
    var gyms: MutableList<Gym>,
    var plans: MutableList<Plan>,
    var templates: MutableList<Template>,
    var endurancePlans: MutableList<EndurancePlan>,
    var bodyweight: MutableList<Bodyweight>,
    var sessions: MutableList<Session>,
    var measurements: MutableList<Measurement>,
    var weeks: WeeksResponse,
    var trend: TrendResponse,
    var progression: ProgressionOverview,
    var muscleVolume: MuscleVolume,
    var tokens: MutableList<ApiTokenInfo>,
    var entitlement: Entitlement,
    var draft: WorkoutDraft?,
    var equipment: HomeEquipment,
) {
    /** Strava connection config; scenes enable the integration with enabled/connected true. */
    var strava: StravaConnection = StravaConnection(enabled = false, connected = false)

    /** In-memory Strava export rows, one per session at most. */
    var stravaExports: MutableList<StravaExportRecord> = mutableListOf()

    /** The intro scene: a fresh account whose onboarding is never marked seen before the first run. */
    var freshAccount: Boolean = false

    /** Coach fixture for the intro: whether the coach is reachable and what the fake answered. */
    var coachAvailable: Boolean = false
    var coachConsented: Boolean = false
    var kickoffCount: Int = 0

    /** Built-in programs the intro's self path can suggest; empty unless a scene seeds them. */
    var programs: MutableList<Program> = mutableListOf()

    /** The active program run after a coach "Diesen Plan starten"; null means none. */
    var programRun: ProgramRun? = null
}

/** Loads one scene by asset folder name; absent means the deterministic baseline without a running draft. */
object MaestroScenes {
    private val scenePattern = Regex("[A-Za-z0-9_-]+")

    /** Whether scene [name] declares `"freshAccount": true`, so the intro must not be marked seen. */
    fun isFreshAccount(
        context: Context,
        name: String?,
    ): Boolean {
        if (name.isNullOrBlank() || !scenePattern.matches(name)) return false
        return runCatching {
            val text =
                context.assets
                    .open("$name/scene.json")
                    .bufferedReader()
                    .use { it.readText() }
            kotlinx.serialization.json.Json
                .parseToJsonElement(text)
                .jsonObject["freshAccount"]
                ?.jsonPrimitive
                ?.booleanOrNull == true
        }.getOrDefault(false)
    }

    fun load(
        context: Context,
        name: String?,
    ): MaestroFixture {
        val fixture = baseline()
        if (name.isNullOrBlank()) return fixture
        require(scenePattern.matches(name)) { "invalid Maestro scene name: $name" }
        val text =
            context.assets
                .open("$name/scene.json")
                .bufferedReader()
                .use { it.readText() }
        val root =
            kotlinx.serialization.json.Json
                .parseToJsonElement(text)
                .jsonObject

        fun <T> decode(
            key: String,
            serializer: kotlinx.serialization.KSerializer<T>,
        ): T? =
            root[key]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.let {
                dev.stammkneipe.makarra.network.MakarraJson
                    .decodeFromJsonElement(serializer, it)
            }

        fun <T> decodeList(
            key: String,
            serializer: kotlinx.serialization.KSerializer<T>,
        ): List<T>? =
            root[key]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.let {
                dev.stammkneipe.makarra.network.MakarraJson
                    .decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(serializer), it)
            }
        root["offline"]?.jsonPrimitive?.booleanOrNull?.let { fixture.offline = it }
        root["freshAccount"]?.jsonPrimitive?.booleanOrNull?.let { fixture.freshAccount = it }
        root["coachAvailable"]?.jsonPrimitive?.booleanOrNull?.let { fixture.coachAvailable = it }
        decode("profile", Profile.serializer())?.let { fixture.profile = it }
        decodeList("exercises", Exercise.serializer())?.let { fixture.exercises = it.toMutableList() }
        decodeList("gyms", Gym.serializer())?.let { fixture.gyms = it.toMutableList() }
        decodeList("plans", Plan.serializer())?.let { fixture.plans = it.toMutableList() }
        decodeList("templates", Template.serializer())?.let { fixture.templates = it.toMutableList() }
        decodeList("endurancePlans", EndurancePlan.serializer())?.let { fixture.endurancePlans = it.toMutableList() }
        decodeList("bodyweight", Bodyweight.serializer())?.let { fixture.bodyweight = it.toMutableList() }
        decodeList("sessions", dev.stammkneipe.makarra.model.SessionSerializer)?.let { fixture.sessions = it.toMutableList() }
        decodeList("measurements", Measurement.serializer())?.let { fixture.measurements = it.toMutableList() }
        decode("weeks", WeeksResponse.serializer())?.let { fixture.weeks = it }
        decode("trend", TrendResponse.serializer())?.let { fixture.trend = it }
        decode("progression", ProgressionOverview.serializer())?.let { fixture.progression = it }
        decode("muscleVolume", MuscleVolume.serializer())?.let { fixture.muscleVolume = it }
        decodeList("tokens", ApiTokenInfo.serializer())?.let { fixture.tokens = it.toMutableList() }
        root["entitlement"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.let {
            fixture.entitlement =
                dev.stammkneipe.makarra.network.MakarraJson
                    .decodeFromJsonElement(dev.stammkneipe.makarra.model.EntitlementSerializer, it)
        }
        root["draft"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonObject?.let { fixture.draft = parseDraft(it) }
        decode("equipment", HomeEquipment.serializer())?.let { fixture.equipment = it }
        decode("strava", StravaConnection.serializer())?.let { fixture.strava = it }
        decodeList("stravaExports", StravaExportRecord.serializer())?.let { fixture.stravaExports = it.toMutableList() }
        return fixture
    }

    private fun parseDraft(root: kotlinx.serialization.json.JsonObject): WorkoutDraft {
        val title = root["title"]?.jsonPrimitive?.contentOrNull ?: "Maestro-Training"
        val performedOn = root["performedOn"]?.jsonPrimitive?.contentOrNull ?: "2026-12-08"
        val specs =
            root["exercises"]?.jsonArray?.mapIndexed { index, element ->
                val obj = element.jsonObject
                SceneDraftExercise(
                    id = obj["id"]?.jsonPrimitive?.contentOrNull ?: "ex-$index",
                    exerciseId = obj["exerciseId"]?.jsonPrimitive?.contentOrNull ?: "bench-press",
                    name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "Bankdrücken",
                    measure =
                        obj["measure"]?.let {
                            dev.stammkneipe.makarra.network.MakarraJson
                                .decodeFromJsonElement(ExerciseMeasure.serializer(), it)
                        } ?: ExerciseMeasure.Reps,
                    equipment =
                        obj["equipment"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.let {
                            dev.stammkneipe.makarra.network.MakarraJson
                                .decodeFromJsonElement(ExerciseEquipment.serializer(), it)
                        },
                    sets =
                        obj["sets"]?.jsonArray?.mapIndexed { setIndex, setElement ->
                            val setObj = setElement.jsonObject
                            SceneDraftSet(
                                id = setObj["id"]?.jsonPrimitive?.contentOrNull ?: "set-$setIndex",
                                reps = setObj["reps"]?.jsonPrimitive?.intOrNull ?: 8,
                                weightKg = setObj["weightKg"]?.jsonPrimitive?.doubleOrNull,
                                done = setObj["done"]?.jsonPrimitive?.booleanOrNull ?: false,
                                warmup = setObj["warmup"]?.jsonPrimitive?.booleanOrNull ?: false,
                            )
                        } ?: listOf(SceneDraftSet()),
                )
            } ?: listOf(SceneDraftExercise())
        return SceneDraft(title, performedOn, specs).build()
    }

    private fun SceneDraft.build(): WorkoutDraft =
        WorkoutDraft(
            clientRequestId = "maestro-draft",
            planId = null,
            title = title,
            performedOn = CalendarDate(performedOn),
            exercises =
                exercises.mapIndexed { index, exercise ->
                    DraftExercise(
                        id = LocalId(exercise.id.ifBlank { "ex-$index" }),
                        exerciseId = exercise.exerciseId,
                        name = exercise.name,
                        kind = ExerciseKind.Strength,
                        measure = exercise.measure,
                        notes = null,
                        sets =
                            exercise.sets.mapIndexed { setIndex, set ->
                                DraftSet(
                                    id = LocalId(set.id.ifBlank { "set-$setIndex" }),
                                    reps = set.reps,
                                    weightKg = set.weightKg,
                                    restSeconds = 90,
                                    done = set.done,
                                    cardio = null,
                                    warmup = set.warmup,
                                    holdSeconds = null,
                                )
                            },
                        superset = null,
                        equipment = exercise.equipment,
                    )
                },
            rest = RestState.Idle,
            startedAt = Instant.parse("2026-12-08T18:00:00Z"),
            recorder = HealthRecorder.Off,
            stopwatch = null,
        )

    /** Deterministic fixture covering every screen: profile, catalog, two gyms, plans, templates, endurance, bodyweight. */
    fun baseline(): MaestroFixture {
        val today = CalendarDate("2026-12-08")
        val exercises =
            mutableListOf(
                exercise("bench-press", "Bankdrücken", "chest", ExerciseEquipment.Barbell, equipmentFree = false),
                exercise("dumbbell-row", "Kurzhantelrudern", "back", ExerciseEquipment.Dumbbell, equipmentFree = false),
                exercise("squat", "Kniebeuge", "quads", ExerciseEquipment.Barbell, equipmentFree = false),
                exercise("push-up", "Liegestütz", "chest", ExerciseEquipment.Bodyweight, equipmentFree = true),
                exercise(
                    "plank",
                    "Unterarmstütz",
                    "abs",
                    ExerciseEquipment.Bodyweight,
                    equipmentFree = true,
                    measure = ExerciseMeasure.Time,
                ),
            )
        val gyms =
            mutableListOf(
                Gym(
                    id = "gym-home",
                    name = "Studio Nord",
                    equipment =
                        listOf(
                            ExerciseEquipment.Barbell,
                            ExerciseEquipment.Dumbbell,
                            ExerciseEquipment.Cable,
                            ExerciseEquipment.Machine,
                            ExerciseEquipment.Bodyweight,
                        ),
                    active = true,
                    createdAt = "2026-01-01T00:00:00Z",
                ),
                Gym(
                    id = "gym-hotel",
                    name = "Hotel Gym",
                    equipment = listOf(ExerciseEquipment.Dumbbell, ExerciseEquipment.Bodyweight, ExerciseEquipment.Band),
                    active = false,
                    createdAt = "2026-01-02T00:00:00Z",
                ),
            )
        val plans =
            mutableListOf(
                plan("plan-today", today, "Oberkörper A", "bench-press", "Bankdrücken"),
                plan("plan-thu", CalendarDate("2026-12-10"), "Beine B", "squat", "Kniebeuge"),
            )
        val templates =
            mutableListOf(
                template("tpl-upper", "Oberkörper A", listOf(1, 4), "bench-press", "Bankdrücken"),
                template("tpl-legs", "Beine B", listOf(2, 5), "squat", "Kniebeuge"),
            )
        val endurance =
            mutableListOf(
                EndurancePlan(
                    id = "endurance-run",
                    plannedOn = today,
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
                    createdAt = "2026-12-07T10:00:00.000Z",
                    updatedAt = "2026-12-07T10:00:00.000Z",
                    summary = EnduranceSummary(0, 648, 468, 0, 1_116, 2_400, 3_600),
                ),
            )
        val weights =
            mutableListOf(
                Bodyweight("bw-1", CalendarDate("2026-12-01"), 82.4, null, "2026-12-01T07:00:00Z"),
                Bodyweight("bw-2", CalendarDate("2026-12-08"), 81.8, "nüchtern", "2026-12-08T07:00:00Z"),
            )
        val sessions = mutableListOf<Session>(bikeSession())
        val weeks =
            WeeksResponse(
                target = 3,
                weeks =
                    (0..51).map { index ->
                        val start = LocalDate.parse("2026-12-07").minusWeeks(51L - index)
                        WeekStat(
                            weekStart = CalendarDate(start.toString()),
                            weekEnd = CalendarDate(start.plusDays(6).toString()),
                            strengthSessions = if (index == 51) 2 else 1 + index % 2,
                            bikeSessions = if (index % 3 == 0) 1 else 0,
                            metTarget = index % 2 == 1,
                        )
                    },
            )
        val trend =
            TrendResponse(
                from = CalendarDate("2026-11-10"),
                to = today,
                points =
                    listOf(
                        TrendPoint("bp-1", CalendarDate("2026-12-01"), 82.4, null),
                        TrendPoint("bp-2", CalendarDate("2026-12-08"), 81.8, "nüchtern"),
                    ),
                latest = TrendPoint("bp-2", CalendarDate("2026-12-08"), 81.8, "nüchtern"),
                deltaKg = -0.6,
                windowDeltaKg = -0.6,
                slopeKgPerWeek = -0.6,
            )
        val progression = ProgressionOverview(emptyList())
        val volume =
            MuscleVolume(
                weeks = emptyList(),
                summary = listOf(MuscleSummary(Muscle.Chest, 6.0, 4.0, 8), MuscleSummary(Muscle.Back, 4.0, 3.0, 8)),
            )
        return MaestroFixture(
            offline = false,
            profile =
                Profile(
                    displayName = "Henry Maestro",
                    heightCm = 181,
                    weeklyStrengthTarget = 3,
                    latestBodyweight = LatestBodyweight(CalendarDate("2026-12-08"), 81.8),
                ),
            exercises = exercises,
            gyms = gyms,
            plans = plans,
            templates = templates,
            endurancePlans = endurance,
            bodyweight = weights,
            sessions = sessions,
            measurements = mutableListOf(),
            weeks = weeks,
            trend = trend,
            progression = progression,
            muscleVolume = volume,
            tokens = mutableListOf(ApiTokenInfo("tok-phone", "Pixel 6", "2026-11-01T10:00:00Z", "2026-12-08T08:00:00Z", null)),
            entitlement = Entitlement.None,
            draft = null,
            equipment = HomeEquipment(gym = true),
        )
    }

    private fun exercise(
        id: String,
        name: String,
        muscleGroup: String,
        equipment: ExerciseEquipment,
        equipmentFree: Boolean,
        measure: ExerciseMeasure = ExerciseMeasure.Reps,
    ): Exercise =
        Exercise(
            id = id,
            userId = null,
            name = name,
            muscleGroup = muscleGroup,
            kind = ExerciseKind.Strength,
            videoUrl = null,
            nameDe = name,
            instructions = emptyList(),
            instructionsDe = emptyList(),
            displayName = name,
            displayInstructions = emptyList(),
            imageCount = 0,
            createdAt = "2026-01-01T00:00:00Z",
            muscles = listOf(ExerciseMuscle(Muscle.entries.first { it.wire == muscleGroup }, MuscleRole.Primary)),
            equipment = equipment,
            notes = null,
            archivedAt = null,
            measure = measure,
            equipmentFree = equipmentFree,
        )

    private fun plan(
        id: String,
        plannedOn: CalendarDate,
        title: String,
        exerciseId: String,
        exerciseName: String,
    ): Plan =
        Plan(
            id = id,
            clientRequestId = null,
            plannedOn = plannedOn,
            title = title,
            notes = null,
            status = PlanStatus.Planned,
            sessionId = null,
            exercises =
                listOf(
                    PlanExercise(
                        id = "$id-ex-1",
                        exerciseId = exerciseId,
                        exerciseName = exerciseName,
                        exerciseNameDe = exerciseName,
                        exerciseDisplayName = exerciseName,
                        position = 0,
                        notes = null,
                        superset = null,
                        warmupSets = emptyList(),
                        sets =
                            listOf(
                                PlanSet(
                                    "$id-set-1",
                                    1,
                                    reps = 8,
                                    weightKg = 60.0,
                                    restSeconds = 90,
                                    durationS = null,
                                    distanceM = null,
                                    level = null,
                                    warmup = false,
                                ),
                            ),
                        exerciseEquipment = ExerciseEquipment.Barbell,
                    ),
                ),
            createdAt = "2026-12-01T09:00:00Z",
            updatedAt = "2026-12-01T09:00:00Z",
        )

    private fun template(
        id: String,
        title: String,
        weekdays: List<Int>,
        exerciseId: String,
        exerciseName: String,
    ): Template =
        Template(
            id = id,
            clientRequestId = null,
            title = title,
            notes = null,
            weekdays = weekdays,
            weights = TemplateWeights.Progressive,
            paused = false,
            exercises =
                listOf(
                    TemplateExercise(
                        id = "$id-ex-1",
                        exerciseId = exerciseId,
                        exerciseName = exerciseName,
                        exerciseNameDe = exerciseName,
                        exerciseDisplayName = exerciseName,
                        position = 0,
                        notes = null,
                        superset = null,
                        warmupSets = emptyList(),
                        sets =
                            listOf(
                                dev.stammkneipe.makarra.model.TemplateSet(
                                    "$id-set-1",
                                    1,
                                    reps = 8,
                                    weightKg = 60.0,
                                    restSeconds = 90,
                                    durationS = null,
                                    distanceM = null,
                                    level = null,
                                    warmup = false,
                                ),
                            ),
                    ),
                ),
            createdAt = "2026-12-01T09:00:00Z",
            updatedAt = "2026-12-01T09:00:00Z",
        )

    private fun bikeSession(): Session =
        Session.Bike(
            BikeSession(
                id = "hist-bike",
                clientRequestId = null,
                performedOn = CalendarDate("2026-12-06"),
                notes = "Lockere Runde",
                durationMin = 45,
                distanceKm = 21.5,
                kcal = 420,
                createdAt = "2026-12-06T10:00:00Z",
                updatedAt = "2026-12-06T10:00:00Z",
            ),
        )
}
