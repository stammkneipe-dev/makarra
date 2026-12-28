package dev.stammkneipe.makarra.demo

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiTokenInfo
import dev.stammkneipe.makarra.model.BikeSession
import dev.stammkneipe.makarra.model.BodyMapSelection
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.E1rmEstimate
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseHistory
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.ExerciseProgress
import dev.stammkneipe.makarra.model.FloatingAction
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.HistoryEntry
import dev.stammkneipe.makarra.model.LiftSummary
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.Milestone
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.MuscleSummary
import dev.stammkneipe.makarra.model.MuscleWeek
import dev.stammkneipe.makarra.model.MuscleWeekVolume
import dev.stammkneipe.makarra.model.NextProgramWorkout
import dev.stammkneipe.makarra.model.PersonalBest
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanExercise
import dev.stammkneipe.makarra.model.PlanOrigin
import dev.stammkneipe.makarra.model.PlanSeriesPreviewRequest
import dev.stammkneipe.makarra.model.PlanSet
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ProgramRunStatus
import dev.stammkneipe.makarra.model.Progression
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.SeriesChange
import dev.stammkneipe.makarra.model.SeriesConflict
import dev.stammkneipe.makarra.model.SeriesCreate
import dev.stammkneipe.makarra.model.SeriesEntry
import dev.stammkneipe.makarra.model.SeriesPreview
import dev.stammkneipe.makarra.model.SeriesSource
import dev.stammkneipe.makarra.model.SeriesSourceInfo
import dev.stammkneipe.makarra.model.SeriesSummary
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.model.StravaConnection
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateSet
import dev.stammkneipe.makarra.model.TemplateWeights
import dev.stammkneipe.makarra.model.TrainingDay
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.CatalogEntry
import dev.stammkneipe.makarra.ui.onboarding.OnboardingEntry
import dev.stammkneipe.makarra.ui.planning.AdjustDraft
import dev.stammkneipe.makarra.ui.planning.EditScope
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.MoveDraft
import dev.stammkneipe.makarra.ui.planning.PlanActiveActions
import dev.stammkneipe.makarra.ui.planning.PlanActiveCard
import dev.stammkneipe.makarra.ui.planning.PlanAdjustActions
import dev.stammkneipe.makarra.ui.planning.PlanAdjustSheet
import dev.stammkneipe.makarra.ui.planning.PlanDraft
import dev.stammkneipe.makarra.ui.planning.PlanListActions
import dev.stammkneipe.makarra.ui.planning.PlanListFlags
import dev.stammkneipe.makarra.ui.planning.PlanListScreen
import dev.stammkneipe.makarra.ui.planning.PlanListState
import dev.stammkneipe.makarra.ui.planning.PlanMoveSheet
import dev.stammkneipe.makarra.ui.planning.PlanSource
import dev.stammkneipe.makarra.ui.planning.PlanUnitEditorScreen
import dev.stammkneipe.makarra.ui.planning.SeriesPreviewShown
import dev.stammkneipe.makarra.ui.planning.SeriesRef
import dev.stammkneipe.makarra.ui.planning.SeriesScope
import dev.stammkneipe.makarra.ui.planning.UnitActions
import dev.stammkneipe.makarra.ui.planning.UnitDraft
import dev.stammkneipe.makarra.ui.planning.UnitEditorActions
import dev.stammkneipe.makarra.ui.planning.WeekStripActions
import dev.stammkneipe.makarra.ui.planning.asEditable
import dev.stammkneipe.makarra.ui.planning.planWeekOverview
import dev.stammkneipe.makarra.ui.progress.ProgressPicker
import dev.stammkneipe.makarra.ui.progress.ProgressSection
import dev.stammkneipe.makarra.ui.settings.SettingsActions
import dev.stammkneipe.makarra.ui.settings.SettingsEntries
import dev.stammkneipe.makarra.ui.settings.SettingsScreen
import dev.stammkneipe.makarra.ui.settings.SettingsState
import dev.stammkneipe.makarra.ui.share.ShareEditor
import dev.stammkneipe.makarra.ui.stats.ExerciseStatsScreen
import dev.stammkneipe.makarra.ui.stats.ExerciseStatsState
import dev.stammkneipe.makarra.ui.stats.KraftStatsBody
import dev.stammkneipe.makarra.ui.stats.KraftStatsScreen
import dev.stammkneipe.makarra.ui.stats.KraftStatsState
import dev.stammkneipe.makarra.ui.stats.ProgressRow
import dev.stammkneipe.makarra.ui.stats.WeekChart
import dev.stammkneipe.makarra.ui.stats.WeekStatsSkeleton
import dev.stammkneipe.makarra.ui.stats.heatmapSections
import dev.stammkneipe.makarra.ui.tracking.HistoryActions
import dev.stammkneipe.makarra.ui.tracking.HistoryScreen
import dev.stammkneipe.makarra.ui.tracking.HistoryState
import dev.stammkneipe.makarra.ui.tracking.StravaExportDialog
import dev.stammkneipe.makarra.ui.tracking.StravaExportHandle
import dev.stammkneipe.makarra.ui.training.BodyMap
import dev.stammkneipe.makarra.ui.training.LiveActions
import dev.stammkneipe.makarra.ui.training.LiveState
import dev.stammkneipe.makarra.ui.training.LiveWorkoutScreen
import dev.stammkneipe.makarra.ui.training.ProgramSectionSkeleton
import dev.stammkneipe.makarra.ui.training.TodayPlanSkeleton
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/**
 * Debug-only store-screenshot scene host (`src/debug`, never in release builds).
 *
 * Launch with extras mirroring the iOS `MAKARRA_DEMO` modes:
 * `scene` = overview|live|stats|heatmap|builder|plan|history|settings|exercise|share|onboarding|nav_today|nav_plan|nav_coach|nav_progress|nav_profile, `dark` = true|false.
 * Every scene renders the real production composables with seeded fake state:
 * no network, no account, no token store, no persistence. Exercise and plan
 * names are data, so they follow the app locale instead of a string resource.
 */
class DemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scene = intent.getStringExtra(EXTRA_SCENE) ?: SCENE_OVERVIEW
        val dark = intent.getBooleanExtra(EXTRA_DARK, false)
        // The scene picks its theme, not the system: keep the status bar icons readable on paper.
        val bar = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
        setContent {
            MakarraTheme(darkTheme = dark) {
                when (scene) {
                    SCENE_LIVE -> LiveScene(rest = true)
                    SCENE_STATS -> StatsScene()
                    SCENE_HEATMAP -> HeatmapScene()
                    SCENE_BUILDER -> BuilderScene()
                    SCENE_PLAN -> PlanScene()
                    SCENE_ENDURANCE -> EnduranceScene()
                    SCENE_ADJUST -> PlanAdjustScene(single = true)
                    SCENE_MOVE -> PlanMoveScene()
                    SCENE_WEEK_CHANGE -> PlanAdjustScene(weekOnly = true, withPreview = true, single = true)
                    SCENE_EDITOR -> PlanEditorScene()
                    SCENE_PREVIEW -> PlanAdjustScene(withPreview = true, single = true)
                    SCENE_CONFLICT -> PlanAdjustScene(withPreview = true, conflicts = true, single = true)
                    SCENE_SKELETON_TODAY -> SkeletonTodayScene()
                    SCENE_SKELETON_PLAN -> SkeletonPlanScene()
                    SCENE_SKELETON_PROGRESS -> SkeletonProgressScene()
                    SCENE_HISTORY -> HistoryScene()
                    SCENE_SETTINGS -> SettingsScene()
                    SCENE_EXERCISE -> ExerciseScene()
                    SCENE_SHARE -> ShareScene()
                    SCENE_STRAVA -> StravaScene()
                    SCENE_ONBOARDING -> OnboardingScene(intent.getStringExtra(EXTRA_STEP))
                    ParityScenes.LIVE, ParityScenes.POSTED, ParityScenes.PICKER, ParityScenes.DETAIL -> ParityScene(scene)
                    in ParityBScenes.all -> ParityBScene(scene)
                    in StudioScenes.all -> StudioScene(scene)
                    in HomeScenes.all -> HomeScene(scene)
                    in CoachScenes.all -> CoachScene(scene)
                    NavScenes.TODAY -> NavScene(AppDestination.Today)
                    NavScenes.PLAN -> NavScene(AppDestination.Plan)
                    NavScenes.COACH -> NavScene(AppDestination.Coach)
                    NavScenes.PROGRESS -> NavScene(AppDestination.Progress)
                    NavScenes.PROFILE -> NavScene(AppDestination.Today, profile = true)
                    else -> OverviewScene()
                }
            }
        }
    }

    companion object {
        const val EXTRA_SCENE = "dev.stammkneipe.makarra.demo.SCENE"
        const val EXTRA_DARK = "dev.stammkneipe.makarra.demo.DARK"
        const val SCENE_OVERVIEW = "overview"
        const val SCENE_LIVE = "live"
        const val SCENE_STATS = "stats"
        const val SCENE_HEATMAP = "heatmap"
        const val SCENE_BUILDER = "builder"
        const val SCENE_PLAN = "plan"
        const val SCENE_ENDURANCE = "endurance"
        const val SCENE_ADJUST = "anpassen"
        const val SCENE_MOVE = "verschieben"
        const val SCENE_WEEK_CHANGE = "wochenaenderung"
        const val SCENE_EDITOR = "editor"
        const val SCENE_PREVIEW = "vorschau"
        const val SCENE_CONFLICT = "konflikt"
        const val SCENE_SKELETON_TODAY = "skeleton_today"
        const val SCENE_SKELETON_PLAN = "skeleton_plan"
        const val SCENE_SKELETON_PROGRESS = "skeleton_progress"
        const val SCENE_HISTORY = "history"
        const val SCENE_SETTINGS = "settings"
        const val SCENE_EXERCISE = "exercise"
        const val SCENE_SHARE = "share"
        const val SCENE_STRAVA = "strava"
        const val SCENE_ONBOARDING = "onboarding"
        const val SCENE_NAV_TODAY = NavScenes.TODAY
        const val SCENE_NAV_PLAN = NavScenes.PLAN
        const val SCENE_NAV_COACH = NavScenes.COACH
        const val SCENE_NAV_PROGRESS = NavScenes.PROGRESS
        const val SCENE_NAV_PROFILE = NavScenes.PROFILE
        const val EXTRA_STEP = "dev.stammkneipe.makarra.demo.STEP"
    }
}

/** Fake-data names follow the locale; all UI chrome stays string resources. */
internal val demoEn: Boolean
    get() = Locale.getDefault().language == "en"

private fun benchName() = if (demoEn) "Bench press" else "Bankdrücken"

private fun squatName() = if (demoEn) "Squat" else "Kniebeuge"

private fun upperBodyName() = if (demoEn) "Upper body A" else "Oberkörper A"

private fun legsName() = if (demoEn) "Legs B" else "Beine B"

internal fun storeWeeks(): WeeksResponse =
    WeeksResponse(
        target = 3,
        weeks =
            listOf(
                "2026-10-26" to 2,
                "2026-11-02" to 3,
                "2026-11-09" to 2,
                "2026-11-16" to 3,
                "2026-11-23" to 3,
                "2026-11-30" to 2,
                "2026-12-07" to 3,
                "2026-12-14" to 2,
            ).map { (start, strength) ->
                WeekStat(
                    weekStart = CalendarDate(start),
                    weekEnd = CalendarDate(start),
                    strengthSessions = strength,
                    bikeSessions = 0,
                    swimSessions = 0,
                    swimMinutes = 0,
                    swimDistanceM = 0,
                    metTarget = strength >= 3,
                )
            },
    )

private fun progression(
    id: String,
    name: String,
    nameDe: String,
    weightKg: Double,
    reps: Int,
    nextKg: Double,
): ExerciseProgress =
    ExerciseProgress(
        exerciseId = id,
        exerciseName = name,
        exerciseNameDe = nameDe,
        exerciseDisplayName = if (demoEn) name else nameDe,
        muscleGroup = "chest",
        lastPerformedOn = CalendarDate("2026-12-08"),
        lastBest = LiftSummary(weightKg = weightKg, reps = reps, durationS = null),
        firstBestInWindow = null,
        sessionsInWindow = 6,
        suggestion = Progression.AddWeight(weightKg = nextKg, reps = reps, sets = 3),
        lastE1rmKg = weightKg * 1.17,
    )

internal fun storeStats(): KraftStatsState =
    KraftStatsState(
        weeks = Load.Ready(storeWeeks()),
        progression =
            Load.Ready(
                listOf(
                    progression("bench", "Bench press", "Bankdrücken", 80.0, 5, 82.5),
                    progression("squat", "Squat", "Kniebeuge", 100.0, 5, 102.5),
                    progression("row", "Barbell row", "Langhantelrudern", 70.0, 8, 72.5),
                ),
            ),
        muscles =
            Load.Ready(
                listOf(
                    MuscleSummary(Muscle.Chest, 9.5, 8.0, 7),
                    MuscleSummary(Muscle.Back, 11.0, 9.0, 7),
                    MuscleSummary(Muscle.Quads, 7.0, 7.5, 7),
                ),
            ),
        muscleWeeks =
            listOf(6.0, 8.0, 9.0, 7.5, 10.0, 12.0, 8.0, 9.5).mapIndexed { index, sets ->
                val monday = LocalDate.parse("2026-10-26").plusWeeks(index.toLong())
                MuscleWeek(
                    weekStart = CalendarDate(monday.toString()),
                    weekEnd = CalendarDate(monday.plusDays(6).toString()),
                    muscles = listOf(MuscleWeekVolume(Muscle.Chest, sets, sets.toInt(), (sets * 400).toInt())),
                    unassignedSets = 0,
                )
            },
    )

/** One exercise's detail with eight sessions of history, so the "Verlauf" chart has a line. */
@Composable
private fun ExerciseScene() {
    val bench = statsBench()
    val entries =
        listOf(70.0, 72.5, 72.5, 75.0, 77.5, 77.5, 80.0, 82.5)
            .mapIndexed { index, kg ->
                HistoryEntry(
                    sessionId = "h$index",
                    performedOn = CalendarDate(LocalDate.parse("2026-10-20").plusWeeks(index.toLong()).toString()),
                    warmupSets = emptyList(),
                    sets = listOf(SetEntry("h$index-1", 1, 5, kg, null, null, null, false)),
                    e1rm = E1rmEstimate(kg * 1.17, 1, 5, kg),
                )
            }.reversed()
    ExerciseStatsScreen(
        ExerciseStatsState.Ready(
            ExerciseHistory(bench, entries),
            PersonalBest("bench", null, null, null, 96.5, null),
        ),
        onBack = {},
    )
}

private fun statsBench(): Exercise =
    Exercise(
        id = "bench",
        userId = null,
        name = "Bench press",
        muscleGroup = "chest",
        kind = ExerciseKind.Strength,
        videoUrl = null,
        nameDe = "Bankdrücken",
        instructions = emptyList(),
        instructionsDe = emptyList(),
        displayName = benchName(),
        displayInstructions = emptyList(),
        imageCount = 0,
        createdAt = "2026-01-01T00:00:00Z",
        muscles = emptyList(),
        equipment = null,
        notes = null,
        archivedAt = null,
    )

/** The photo editor over a finished workout; no share source, so records and the week stay out. */
@Composable
private fun ShareScene() {
    val stored = storeSession("share", "2026-12-14", benchName())
    val session = (stored as? Session.Strength)?.session ?: return
    ShareEditor(session.copy(exercises = session.exercises + squatExercise())) {}
}

private fun squatExercise(): SessionExercise =
    SessionExercise(
        id = "share-ex2",
        exerciseId = "squat",
        exerciseName = "Squat",
        exerciseNameDe = "Kniebeuge",
        exerciseDisplayName = squatName(),
        position = 2,
        notes = null,
        superset = null,
        warmupSets = emptyList(),
        sets = listOf(SetEntry("share-s3", 1, 5, 100.0, null, null, null, false)),
    )

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun OverviewScene() {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.destination_kraft)) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            item {
                DashCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            stringResource(R.string.planning_today),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(upperBodyName(), style = MaterialTheme.typography.titleLarge)
                        DashMutedText(stringResource(R.string.planning_exercise_count, 5))
                        ProminentButton(onClick = {}, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.planning_start))
                        }
                    }
                }
            }
            item { DashCard { WeekChart(storeWeeks()) } }
        }
    }
}

@Composable
private fun DashMutedText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

internal object NoOpLiveActions : LiveActions {
    override fun toggle(
        exercise: LocalId,
        set: LocalId,
    ) = Unit

    override fun edit(
        exercise: LocalId,
        set: LocalId,
        reps: Int,
        weightKg: Double?,
    ) = Unit

    override fun editEffort(
        exercise: LocalId,
        set: LocalId,
        setType: SetType,
        rpe: Double?,
        rir: Int?,
    ) = Unit

    override fun add(exercise: Exercise) = Unit

    override fun removeSet(
        exercise: LocalId,
        set: LocalId,
    ) = Unit

    override fun skipRest() = Unit

    override fun startStopwatch(
        exercise: LocalId,
        set: LocalId,
    ) = Unit

    override fun completeStopwatch() = Unit

    override fun perform(action: FloatingAction) = Unit

    override fun linkWithNext(exercise: LocalId) = Unit

    override fun unlink(exercise: LocalId) = Unit

    override fun suggestWarmups(exercise: LocalId) = Unit

    override fun addWorkSet(exercise: LocalId) = Unit

    override fun addWarmupSet(exercise: LocalId) = Unit

    override fun setRest(
        exercise: LocalId,
        seconds: Int,
    ) = Unit

    override fun copyPrevious(
        exercise: LocalId,
        set: LocalId,
    ) = Unit

    override fun toggleWarmup(
        exercise: LocalId,
        set: LocalId,
    ) = Unit

    override fun moveExercise(
        exercise: LocalId,
        move: ExerciseMove,
    ) = Unit

    override fun swap(
        exercise: LocalId,
        replacement: Exercise,
    ) = Unit

    override fun dismissNotice() = Unit

    override fun finish() = Unit

    override fun discard() = Unit
}

private fun set(
    id: String,
    reps: Int,
    weightKg: Double?,
    done: Boolean,
    warmup: Boolean = false,
): DraftSet =
    DraftSet(
        id = LocalId(id),
        reps = reps,
        weightKg = weightKg,
        restSeconds = 90,
        done = done,
        cardio = null,
        warmup = warmup,
        holdSeconds = null,
    )

internal fun demoDraft(withRest: Boolean): WorkoutDraft {
    val bench =
        DraftExercise(
            id = LocalId("ex-bench"),
            exerciseId = "bench-press",
            name = benchName(),
            kind = ExerciseKind.Strength,
            measure = ExerciseMeasure.Reps,
            notes = null,
            sets =
                listOf(
                    set("s1", 5, 60.0, done = true, warmup = true),
                    set("s2", 5, 80.0, done = true),
                    set("s3", 5, 80.0, done = false),
                    set("s4", 4, 80.0, done = false),
                ),
            superset = null,
            equipment = ExerciseEquipment.Barbell,
        )
    val squat =
        DraftExercise(
            id = LocalId("ex-squat"),
            exerciseId = "squat",
            name = squatName(),
            kind = ExerciseKind.Strength,
            measure = ExerciseMeasure.Reps,
            notes = null,
            sets = listOf(set("s5", 5, 100.0, done = false), set("s6", 5, 100.0, done = false)),
            superset = null,
            equipment = ExerciseEquipment.Barbell,
        )
    return WorkoutDraft(
        clientRequestId = "demo-request",
        planId = null,
        title = upperBodyName(),
        performedOn = CalendarDate("2026-12-14"),
        exercises = listOf(bench, squat),
        rest =
            if (withRest) {
                RestState.Running(endsAt = Instant.now().plusSeconds(75), totalSeconds = 90)
            } else {
                RestState.Idle
            },
        startedAt = Instant.now().minusSeconds(600),
        recorder = HealthRecorder.Off,
        stopwatch = null,
    )
}

/** The real live screen with the demo draft: options menu, exercise cards and the floating bar. */
@Composable
private fun LiveScene(rest: Boolean) {
    LiveWorkoutScreen(LiveState.Active(demoDraft(rest)), NoOpLiveActions, onAddExercise = {})
}

@Composable
private fun StatsScene() {
    KraftStatsScreen(storeStats(), onOpen = {}, onBack = {})
}

private const val HEAT_WEEKS = 52L
private const val HEAT_MAX_LEVEL = 4
private const val HEAT_MINUTES = 60

/**
 * A full training year for the heatmap scene: the weeks set the calendar window, the days colour
 * the cells, and the milestones fill the ladder. Deterministic, no network, no clock.
 */
private fun heatDemo(): WeeksResponse {
    val end = LocalDate.parse("2026-12-14")
    val start = end.minusWeeks(HEAT_WEEKS - 1).with(DayOfWeek.MONDAY)
    val pattern = listOf(3, 2, 2, 3, 1, 3, 2, 0)
    val weeks = mutableListOf<WeekStat>()
    val days = mutableListOf<TrainingDay>()
    var monday = start
    var index = 0
    while (!monday.isAfter(end)) {
        val strength = pattern[index % pattern.size]
        weeks +=
            WeekStat(
                weekStart = CalendarDate(monday.toString()),
                weekEnd = CalendarDate(monday.plusDays(6).toString()),
                strengthSessions = strength,
                bikeSessions = if (index % 9 == 4) 1 else 0,
                swimSessions = 0,
                swimMinutes = 0,
                swimDistanceM = 0,
                metTarget = strength >= 3,
            )
        repeat(strength) { offset ->
            days +=
                TrainingDay(
                    performedOn = CalendarDate(monday.plusDays(listOf(0L, 2L, 4L)[offset]).toString()),
                    sessions = 1,
                    strengthSessions = 1,
                    bikeSessions = 0,
                    swimSessions = 0,
                    minutes = HEAT_MINUTES,
                    distanceM = 0,
                    level = minOf(strength, HEAT_MAX_LEVEL),
                )
        }
        monday = monday.plusWeeks(1)
        index++
    }
    return WeeksResponse(
        target = 3,
        weeks = weeks,
        days = days,
        milestones =
            listOf(
                Milestone(id = "sessions-50", kind = "sessions", threshold = 50, value = 63, achieved = true),
                Milestone(id = "sessions-100", kind = "sessions", threshold = 100, value = 63, achieved = false),
                Milestone(id = "streak-5", kind = "streak", threshold = 5, value = 6, achieved = true),
                Milestone(id = "streak-10", kind = "streak", threshold = 10, value = 6, achieved = false),
            ),
    )
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun HeatmapScene() {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title)) },
                navigationIcon = { BackButton(onBack = {}) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            heatmapSections(Load.Ready(heatDemo()))
            item { DashSectionTitle(stringResource(R.string.stats_progression_title)) }
            item {
                DashCard {
                    listOf(
                        progression("bench", "Bench press", "Bankdrücken", 80.0, 5, 82.5),
                        progression("squat", "Squat", "Kniebeuge", 100.0, 5, 102.5),
                        progression("row", "Barbell row", "Langhantelrudern", 70.0, 8, 72.5),
                    ).forEach { ProgressRow(it, onOpen = {}) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun BuilderScene() {
    var selection by remember {
        mutableStateOf(BodyMapSelection(muscles = setOf(Muscle.Chest, Muscle.Shoulders, Muscle.Triceps)))
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.session_builder_title)) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().padding(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            BodyMap(
                selection = selection,
                onToggle = { selection = selection.toggle(it) },
            )
            Text(
                stringResource(R.string.session_builder_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.session_builder_suggest))
            }
        }
    }
}

private fun planSet(
    id: String,
    setNumber: Int,
    reps: Int,
    weightKg: Double?,
    warmup: Boolean = false,
) = PlanSet(
    id = id,
    setNumber = setNumber,
    reps = reps,
    weightKg = weightKg,
    restSeconds = 90,
    durationS = null,
    distanceM = null,
    level = null,
    warmup = warmup,
)

private fun planExercise(
    id: String,
    name: String,
    nameDe: String,
    sets: Int,
): PlanExercise =
    PlanExercise(
        id = id,
        exerciseId = id,
        exerciseName = name,
        exerciseNameDe = nameDe,
        exerciseDisplayName = if (demoEn) name else nameDe,
        position = 1,
        notes = null,
        superset = null,
        warmupSets = listOf(planSet("$id-w1", 1, 8, 40.0, warmup = true)),
        sets = (1..sets).map { planSet("$id-s$it", it, 5, 80.0) },
    )

internal fun storePlan(): Plan =
    Plan(
        id = "demo-plan",
        clientRequestId = null,
        plannedOn = CalendarDate("2026-12-14"),
        title = upperBodyName(),
        notes = null,
        status = PlanStatus.Planned,
        sessionId = null,
        exercises =
            listOf(
                planExercise("bench-press", "Bench press", "Bankdrücken", 3),
                planExercise("squat", "Squat", "Kniebeuge", 3),
            ),
        createdAt = "2026-12-14T08:00:00Z",
        updatedAt = "2026-12-14T08:00:00Z",
    )

internal fun storeTemplate(): Template =
    Template(
        id = "demo-template",
        clientRequestId = null,
        title = legsName(),
        notes = null,
        weekdays = listOf(2, 5),
        weights = TemplateWeights.Progressive,
        paused = false,
        exercises =
            listOf(
                TemplateExercise(
                    id = "tpl-squat",
                    exerciseId = "squat",
                    exerciseName = "Squat",
                    exerciseNameDe = "Kniebeuge",
                    exerciseDisplayName = if (demoEn) "Squat" else "Kniebeuge",
                    position = 1,
                    notes = null,
                    superset = null,
                    warmupSets = emptyList(),
                    sets =
                        listOf(
                            TemplateSet(
                                id = "tpl-squat-s1",
                                setNumber = 1,
                                reps = 5,
                                weightKg = 100.0,
                                restSeconds = 120,
                                durationS = null,
                                distanceM = null,
                                level = null,
                                warmup = false,
                            ),
                        ),
                ),
            ),
        createdAt = "2026-12-01T08:00:00Z",
        updatedAt = "2026-12-01T08:00:00Z",
    )

internal object StorePlanActions : PlanListActions {
    override fun start(plan: Plan) = Unit

    override fun skip(plan: Plan) = Unit

    override fun delete(plan: Plan) = Unit

    override fun newTemplate() = Unit

    override fun newPlan(date: CalendarDate?) = Unit

    override fun editTemplate(template: Template) = Unit

    override fun deleteTemplate(template: Template) = Unit

    override fun pause(
        template: Template,
        paused: Boolean,
    ) = Unit

    override fun dismissFailure() = Unit
}

private fun demoRun(): ProgramRun =
    ProgramRun(
        id = "demo-run",
        clientRequestId = null,
        programId = "gzclp",
        title = upperBodyName(),
        status = ProgramRunStatus.Active,
        weekdays = listOf(1, 3, 5),
        progressive = true,
        sessionsPerWeek = 3,
        weeks = 8,
        deloadWeek = null,
        sessionsDone = 9,
        sessionsTotal = 24,
        startedOn = CalendarDate("2026-11-02"),
        finishedOn = null,
        next =
            NextProgramWorkout(
                number = 10,
                week = 4,
                workoutTitle = "B",
                deload = false,
                planId = "demo-plan",
                plannedOn = CalendarDate("2026-12-16"),
            ),
        workouts = emptyList(),
        exercises = emptyList(),
        summary = null,
        createdAt = "2026-11-02T08:00:00Z",
        updatedAt = "2026-12-14T08:00:00Z",
    )

private fun demoProgramPlan(): Plan =
    storePlan().copy(
        id = "demo-plan",
        plannedOn = CalendarDate("2026-12-16"),
        programRunId = "demo-run",
        programSession = 2,
        origin = PlanOrigin.Program("demo-run", CalendarDate("2026-12-16"), 3, moved = false),
    )

private fun demoRoutinePlan(): Plan =
    storePlan().copy(
        id = "demo-plan-routine",
        plannedOn = CalendarDate("2026-12-18"),
        title = legsName(),
        origin = PlanOrigin.Routine("demo-template", CalendarDate("2026-12-18"), 5, moved = false),
    )

internal fun demoWeekPlans(): List<Plan> = listOf(demoProgramPlan(), demoRoutinePlan(), storePlan())

/** A real cold load of Heute: plan card, program card, and week chart, all Loading. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun SkeletonTodayScene() {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.destination_today)) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.section),
        ) {
            item { TodayPlanSkeleton() }
            item { ProgramSectionSkeleton() }
            item { WeekStatsSkeleton() }
        }
    }
}

/** A real cold load of Plan: the header and week are known, the list and templates are not. */
@Composable
private fun SkeletonPlanScene() {
    PlanListScreen(
        state =
            PlanListState(
                today = CalendarDate("2026-12-14"),
                plans = Load.Loading,
                templates = Load.Loading,
            ),
        actions = StorePlanActions,
        onBack = {},
        header = {
            item {
                PlanActiveCard(
                    program = demoRun(),
                    routines = listOf(storeTemplate()),
                    actions = PlanActiveActions(),
                )
            }
        },
        week = {
            planWeekOverview(
                weekStart = CalendarDate("2026-12-14"),
                selected = null,
                today = CalendarDate("2026-12-14"),
                actions = WeekStripActions(),
            )
        },
    )
}

/** A real cold load of Fortschritt: the picker is known, the stats sections are not. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun SkeletonProgressScene() {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.destination_progress)) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            ProgressPicker(ProgressSection.Overview) {}
            KraftStatsBody(KraftStatsState(), {}, Modifier.weight(1f))
        }
    }
}

/** Read-only endurance cards alone, so the screenshot needs no scrolling. */
@Composable
private fun EnduranceScene() {
    val today = CalendarDate("2026-12-14")
    PlanListScreen(
        state =
            PlanListState(
                today = today,
                plans = Load.Ready(emptyList()),
                templates = Load.Ready(emptyList()),
                endurancePlans = Load.Ready(demoEndurancePlans),
            ),
        actions = StorePlanActions,
        onBack = {},
        flags = PlanListFlags(selectedDay = today),
    )
}

@Composable
private fun PlanScene() {
    val today = CalendarDate("2026-12-14")
    PlanListScreen(
        state =
            PlanListState(
                today = today,
                plans = Load.Ready(demoWeekPlans()),
                templates = Load.Ready(listOf(storeTemplate())),
                endurancePlans = Load.Ready(demoEndurancePlans),
            ),
        actions = StorePlanActions,
        onBack = {},
        flags = PlanListFlags(unitActions = UnitActions(move = true, edit = true)),
        header = {
            item {
                PlanActiveCard(
                    program = demoRun(),
                    routines = listOf(storeTemplate()),
                    actions = PlanActiveActions(),
                )
            }
        },
        week = {
            planWeekOverview(
                weekStart = CalendarDate("2026-12-14"),
                selected = null,
                today = today,
                actions = WeekStripActions(),
            )
        },
    )
}

private fun demoPreview(
    change: SeriesChange,
    conflicts: Boolean,
    skips: Boolean = false,
): SeriesPreview =
    SeriesPreview(
        source = SeriesSourceInfo("program", programRunId = "demo-run", title = upperBodyName()),
        change = change,
        revision = "demo-revision",
        today = CalendarDate("2026-12-14"),
        entries =
            listOfNotNull(
                SeriesEntry(
                    "demo-plan",
                    "move",
                    "weekday_changed",
                    CalendarDate("2026-12-16"),
                    CalendarDate("2026-12-15"),
                    3,
                    2,
                    upperBodyName(),
                    programSession = 2,
                ),
                if (skips) {
                    SeriesEntry(
                        "demo-plan-skip",
                        "skip",
                        "explicit",
                        CalendarDate("2026-12-18"),
                        CalendarDate("2026-12-18"),
                        5,
                        5,
                        legsName(),
                        programSession = 3,
                    )
                } else {
                    null
                },
                SeriesEntry(
                    "demo-plan-today",
                    "keep",
                    "today",
                    CalendarDate("2026-12-14"),
                    CalendarDate("2026-12-14"),
                    1,
                    1,
                    upperBodyName(),
                ),
            ),
        creates = listOf(SeriesCreate(CalendarDate("2026-12-19"), 6, upperBodyName(), 4)),
        conflicts =
            if (conflicts) {
                listOf(SeriesConflict("demo-plan", "target_occupied", CalendarDate("2026-12-15"), "demo-plan-routine"))
            } else {
                emptyList()
            },
        summary =
            SeriesSummary(
                move = 1,
                skip = if (skips) 1 else 0,
                keep = 1,
                create = 1,
                conflicts = if (conflicts) 1 else 0,
            ),
    )

@Composable
private fun PlanAdjustScene(
    weekOnly: Boolean = false,
    withPreview: Boolean = false,
    conflicts: Boolean = false,
    single: Boolean = false,
    weekCapability: Boolean = true,
) {
    PlanScene()
    val change = SeriesChange.Weekdays(listOf(2, 4, 6))
    val request =
        PlanSeriesPreviewRequest(
            source = SeriesSource.Program("demo-run"),
            change = change,
            weekStart = CalendarDate("2026-12-14").takeIf { weekOnly },
        )
    PlanAdjustSheet(
        adjust =
            AdjustDraft(
                series =
                    if (single) {
                        listOf(SeriesRef.Program(demoRun()))
                    } else {
                        listOf(SeriesRef.Program(demoRun()), SeriesRef.Routine(storeTemplate()))
                    },
                days = setOf(2, 4, 6),
                scope = if (weekOnly) SeriesScope.Week else SeriesScope.Permanent,
                canWeekScope = weekCapability,
                canPreview = true,
                weekStart = CalendarDate("2026-12-14"),
                weekEnd = CalendarDate("2026-12-20"),
                shown =
                    if (withPreview) {
                        SeriesPreviewShown(request, demoPreview(change, conflicts, skips = weekOnly))
                    } else {
                        null
                    },
            ),
        failure = null,
        actions = PlanAdjustActions(),
    )
}

@Composable
private fun PlanMoveScene() {
    PlanScene()
    PlanMoveSheet(
        move =
            MoveDraft(
                plan = demoProgramPlan(),
                targets = (14..20).map { CalendarDate("2026-12-$it") },
                date = CalendarDate("2026-12-15"),
            ),
        failure = null,
        onPick = {},
        onConfirm = {},
        onClose = {},
    )
}

@Composable
private fun PlanEditorScene() {
    val plan = demoProgramPlan()
    PlanUnitEditorScreen(
        unit =
            UnitDraft(
                plan = plan,
                draft = PlanDraft.of(PlanSource.FromStarter, plan.title, plan.exercises.map { it.asEditable() }),
                scopes = listOf(EditScope.Unit, EditScope.Week, EditScope.ProgramPosition),
                scope = EditScope.Week,
                dirty = true,
            ),
        failure = null,
        actions =
            UnitEditorActions(
                edit = {},
                addExercise = {},
                chooseScope = {},
                save = {},
                applyPreview = {},
                back = {},
            ),
    )
}

internal fun storeSession(
    id: String,
    on: String,
    title: String,
): Session {
    val name = if (demoEn) "Bench press" else "Bankdrücken"
    return Session.Strength(
        StrengthSession(
            id = id,
            performedOn = CalendarDate(on),
            notes = null,
            exercises =
                listOf(
                    SessionExercise(
                        id = "$id-ex1",
                        exerciseId = "bench-press",
                        exerciseName = "Bench press",
                        exerciseNameDe = "Bankdrücken",
                        exerciseDisplayName = name,
                        position = 1,
                        notes = null,
                        superset = null,
                        warmupSets = emptyList(),
                        sets =
                            listOf(
                                SetEntry("$id-s1", 1, 5, 80.0, null, null, null, false),
                                SetEntry("$id-s2", 2, 5, 80.0, null, null, null, false),
                            ),
                    ),
                ),
            createdAt = "2026-12-14T08:00:00Z",
            updatedAt = "2026-12-14T08:00:00Z",
        ),
    )
}

internal object StoreHistoryActions : HistoryActions {
    override fun select(filter: dev.stammkneipe.makarra.model.WorkoutType?) = Unit

    override fun open(session: Session) = Unit

    override fun delete(session: Session) = Unit

    override fun dismissFailure() = Unit
}

/** The real export dialog over the demo API: the form, then the preview after "Vorschau". */
@Composable
private fun StravaScene() {
    val session = storeSession("demo-strava", "2026-12-14", "Bankdrücken")
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        StravaExportDialog(session, StravaExportHandle(demoStravaApi), close = {})
    }
}

@Composable
private fun HistoryScene() {
    HistoryScreen(
        state =
            HistoryState(
                sessions =
                    Load.Ready(
                        listOf(
                            storeSession("hist-1", "2026-12-14", upperBodyName()),
                            storeSession("hist-2", "2026-12-11", legsName()),
                            Session.Bike(
                                BikeSession(
                                    id = "hist-3",
                                    performedOn = CalendarDate("2026-12-09"),
                                    notes = null,
                                    durationMin = 45,
                                    distanceKm = 18.5,
                                    kcal = 420,
                                    createdAt = "2026-12-09T08:00:00Z",
                                    updatedAt = "2026-12-09T08:00:00Z",
                                ),
                            ),
                        ),
                    ),
            ),
        actions = StoreHistoryActions,
    )
}

private object NoOpSettingsActions : SettingsActions {
    override fun saveProfile(
        original: Profile,
        displayName: String,
        heightText: String,
        target: Int,
    ) = Unit

    override fun warmups(on: Boolean) = Unit

    override fun keepScreenOn(on: Boolean) = Unit

    override fun reminder(on: Boolean) = Unit

    override fun revoke(id: String) = Unit

    override fun createToken() = Unit

    override fun export() = Unit

    override fun redeem(code: String) = Unit

    override fun delete() = Unit

    override fun dismiss() = Unit
}

@Composable
private fun SettingsScene() {
    SettingsScreen(
        state =
            SettingsState(
                profile =
                    Load.Ready(
                        Profile(
                            displayName = "Alex",
                            heightCm = 182,
                            weeklyStrengthTarget = 3,
                            latestBodyweight = null,
                        ),
                    ),
                tokens =
                    Load.Ready(
                        listOf(
                            ApiTokenInfo(
                                id = "demo-token",
                                name = if (demoEn) "Coach bot" else "Coach-Bot",
                                createdAt = "2026-12-01T08:00:00Z",
                                lastUsedAt = null,
                                revokedAt = null,
                            ),
                        ),
                    ),
                suggestWarmups = true,
                keepScreenOn = true,
                reminder = true,
                strava = StravaConnection(enabled = true, connected = true),
            ),
        actions = NoOpSettingsActions,
        entries =
            SettingsEntries(
                catalog = { CatalogEntry {} },
                onboarding = { OnboardingEntry {} },
            ),
    )
}
