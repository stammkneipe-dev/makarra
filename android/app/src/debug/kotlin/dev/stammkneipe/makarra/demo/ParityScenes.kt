package dev.stammkneipe.makarra.demo

import android.content.Context
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.room.Room
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.data.MirrorRepository
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.model.ExerciseSettings
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateWeights
import dev.stammkneipe.makarra.ui.exercises.CatalogDeps
import dev.stammkneipe.makarra.ui.exercises.ExerciseDetailScreen
import dev.stammkneipe.makarra.ui.exercises.ExerciseDetailState
import dev.stammkneipe.makarra.ui.exercises.ExercisePicker
import dev.stammkneipe.makarra.ui.exercises.MachineSettingsDeps
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.LocalTemplateSaver
import dev.stammkneipe.makarra.ui.planning.TemplateSaver
import dev.stammkneipe.makarra.ui.training.ExerciseSources
import dev.stammkneipe.makarra.ui.training.LiveState
import dev.stammkneipe.makarra.ui.training.LiveWorkoutScreen
import dev.stammkneipe.makarra.ui.training.PostedScreen
import java.lang.reflect.Proxy

/**
 * Debug-only scenes for the iOS-parity PR screenshots: the live workout with a stored machine setting, the posted
 * screen with "Als Vorlage speichern", the picker's create row, and the exercise detail with its video. Every
 * API call but the settings read fails; nothing leaves the device.
 */
internal object ParityScenes {
    const val LIVE = "parity-live"
    const val POSTED = "parity-posted"
    const val PICKER = "parity-picker"
    const val DETAIL = "parity-detail"
}

/** A [MakarraApi] that answers only the machine settings read; anything else throws. */
private val settingsOnlyApi: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { _, method, args ->
        if (method.name == "exerciseSettings") {
            ExerciseSettings(args.first().toString(), listOf(ExerciseSetting("Sitz", "4"), ExerciseSetting("Polster", "2")), null)
        } else {
            error("demo: ${method.name} is not available")
        }
    } as MakarraApi

@Composable
internal fun ParityScene(scene: String) {
    when (scene) {
        ParityScenes.LIVE ->
            LiveWorkoutScreen(
                LiveState.Active(demoDraft(withRest = true)),
                NoOpLiveActions,
                onAddExercise = {},
                sources = ExerciseSources(settings = MachineSettingsDeps(settingsOnlyApi) {}),
            )
        ParityScenes.POSTED ->
            CompositionLocalProvider(LocalTemplateSaver provides TemplateSaver { _, title -> Call.Ok(savedTemplate(title)) }) {
                PostedScreen(LiveState.Posted(postedSession(), postedTitle(), savedOnServer = true), {}, {})
            }
        ParityScenes.PICKER -> {
            val context = LocalContext.current
            val deps = remember { catalogDeps(context) }
            ExercisePicker(
                listOf(pickerExercise("bench", "Bankdrücken"), pickerExercise("row", "Kabelrudern")),
                {},
                Modifier.safeDrawingPadding(),
                create = deps,
            )
        }
        else ->
            ExerciseDetailScreen(
                ExerciseDetailState.Shown(pickerExercise("bench", "Bankdrücken").copy(videoUrl = "https://example.com/bench")),
                onBack = {},
                onSettings = {},
            )
    }
}

private fun catalogDeps(context: Context): CatalogDeps {
    val db = Room.inMemoryDatabaseBuilder(context, MakarraDatabase::class.java).build()
    return CatalogDeps(MirrorRepository(db, settingsOnlyApi) { "de" }, settingsOnlyApi) {}
}

private fun postedTitle() = if (demoEn) "Upper body A" else "Oberkörper A"

private fun postedSession(): StrengthSession {
    val name = if (demoEn) "Bench press" else "Bankdrücken"
    return StrengthSession(
        id = "srv-demo",
        clientRequestId = "demo-request",
        performedOn = CalendarDate("2026-12-14"),
        notes = postedTitle(),
        exercises =
            listOf(
                SessionExercise(
                    id = "demo-ex1",
                    exerciseId = "bench-press",
                    exerciseName = "Bench press",
                    exerciseNameDe = "Bankdrücken",
                    exerciseDisplayName = name,
                    position = 0,
                    notes = null,
                    superset = null,
                    warmupSets = emptyList(),
                    sets = (1..3).map { SetEntry("demo-s$it", it, 5, 80.0, null, null, null, false) },
                ),
            ),
        createdAt = "2026-12-14T08:00:00Z",
        updatedAt = "2026-12-14T08:00:00Z",
    )
}

private fun pickerExercise(
    id: String,
    name: String,
) = Exercise(
    id = id,
    userId = null,
    name = name,
    muscleGroup = "chest",
    kind = ExerciseKind.Strength,
    videoUrl = null,
    nameDe = name,
    instructions = listOf("Lie on the bench.", "Lower the bar to the chest.", "Press it up."),
    instructionsDe = listOf("Leg dich auf die Bank.", "Senke die Stange zur Brust.", "Drück sie hoch."),
    displayName = name,
    displayInstructions = listOf("Leg dich auf die Bank.", "Senke die Stange zur Brust.", "Drück sie hoch."),
    imageCount = 0,
    createdAt = "2026-01-01T00:00:00Z",
    muscles = emptyList(),
    equipment = null,
    notes = null,
    archivedAt = null,
    measure = ExerciseMeasure.Reps,
)

private fun savedTemplate(title: String) =
    Template(
        id = "t-demo",
        clientRequestId = null,
        title = title,
        notes = null,
        weekdays = emptyList(),
        weights = TemplateWeights.Progressive,
        paused = false,
        exercises = emptyList(),
        createdAt = "2026-12-14T08:00:00Z",
        updatedAt = "2026-12-14T08:00:00Z",
    )
