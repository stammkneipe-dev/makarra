package dev.stammkneipe.makarra.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateSet
import dev.stammkneipe.makarra.model.TemplateWeights
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.LocalTemplateSaver
import dev.stammkneipe.makarra.ui.planning.PlanDraft
import dev.stammkneipe.makarra.ui.planning.PlanEditorActions
import dev.stammkneipe.makarra.ui.planning.PlanEditorScreen
import dev.stammkneipe.makarra.ui.planning.PlanSheetState
import dev.stammkneipe.makarra.ui.planning.TemplateEditorActions
import dev.stammkneipe.makarra.ui.planning.TemplateEditorScreen
import dev.stammkneipe.makarra.ui.planning.TemplateEditorState
import dev.stammkneipe.makarra.ui.planning.TemplateEditorViewModel
import dev.stammkneipe.makarra.ui.planning.TemplateSaver
import dev.stammkneipe.makarra.ui.tracking.DetailContext
import dev.stammkneipe.makarra.ui.tracking.WorkoutDetailScreen
import dev.stammkneipe.makarra.ui.tracking.WorkoutEditorActions
import dev.stammkneipe.makarra.ui.tracking.WorkoutEditorState
import java.lang.reflect.Proxy

/** Debug-only scenes for the history and template parity PR (worker B). No call leaves the device. */
internal object ParityBScenes {
    const val DETAIL = "parity-b-detail"
    const val EDIT = "parity-b-edit"
    const val TEMPLATE = "parity-b-template"
    const val SOURCES = "parity-b-sources"

    val all = setOf(DETAIL, EDIT, TEMPLATE, SOURCES)
}

private val noApi: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { _, method, _ ->
        error("demo: ${method.name} is not available")
    } as MakarraApi

@Composable
internal fun ParityBScene(scene: String) {
    val today = CalendarDate("2026-12-14")
    val context = DetailContext(today, null, {}, {})
    when (scene) {
        ParityBScenes.DETAIL ->
            CompositionLocalProvider(LocalTemplateSaver provides TemplateSaver { _, _ -> Call.Err(error()) }) {
                val state = WorkoutEditorState(session = Session.Strength(demoWorkout()), loading = false)
                WorkoutDetailScreen(state, DemoEditor, context)
            }
        ParityBScenes.EDIT ->
            WorkoutDetailScreen(
                WorkoutEditorState(session = Session.Strength(demoWorkout()), loading = false, editing = true),
                DemoEditor,
                context,
            )
        ParityBScenes.TEMPLATE -> {
            val model = remember { TemplateEditorViewModel(TemplateEditorState.edit(demoTemplate()), noApi) }
            val state by model.state.collectAsState()
            TemplateEditorScreen(state, TemplateEditorActions(model) {}, onBack = {})
        }
        else ->
            PlanEditorScreen(
                PlanSheetState(lastWorkout = demoWorkout(), loaded = true),
                today,
                NoPlanEditorActions,
            )
    }
}

private fun error(): Nothing = throw IllegalStateException("demo")

private fun bench() = if (demoEn) "Bench press" else "Bankdrücken"

private fun row() = if (demoEn) "Cable row" else "Kabelrudern"

private fun demoWorkout() =
    StrengthSession(
        id = "demo-s",
        performedOn = CalendarDate("2026-12-11"),
        notes = if (demoEn) "Upper body A" else "Oberkörper A",
        exercises =
            listOf(
                SessionExercise(
                    "e1",
                    "bench",
                    "Bench press",
                    "Bankdrücken",
                    bench(),
                    ExerciseMeasure.Reps,
                    1,
                    null,
                    1,
                    warmupSets = listOf(SetEntry("w1", 1, 10, 20.0, null, null, null, true)),
                    sets =
                        listOf(
                            SetEntry("t1", 1, 8, 80.0, null, null, null, false, SetType.Normal, rpe = 8.0),
                            SetEntry("t2", 2, 6, 82.5, null, null, null, false),
                        ),
                ),
                SessionExercise(
                    "e2",
                    "row",
                    "Cable row",
                    "Kabelrudern",
                    row(),
                    ExerciseMeasure.Reps,
                    2,
                    null,
                    1,
                    warmupSets = emptyList(),
                    sets = listOf(SetEntry("t3", 1, 10, 60.0, null, null, null, false)),
                ),
            ),
        createdAt = "2026-12-11T18:00:00Z",
        updatedAt = "2026-12-12T09:00:00Z",
    )

private fun demoTemplate(): Template {
    fun set(n: Int) = TemplateSet("", n, 8, 80.0, 150, null, null, null, false)

    fun entry(
        id: String,
        name: String,
        position: Int,
    ) = TemplateExercise(
        "",
        id,
        name,
        name,
        name,
        ExerciseMeasure.Reps,
        position,
        null,
        null,
        warmupSets = emptyList(),
        sets = (1..3).map(::set),
    )
    return Template(
        id = "demo-t",
        clientRequestId = null,
        title = if (demoEn) "Upper body A" else "Oberkörper A",
        notes = null,
        weekdays = listOf(1, 4),
        weights = TemplateWeights.Progressive,
        paused = false,
        exercises = listOf(entry("bench", bench(), 0), entry("row", row(), 1)),
        createdAt = "2026-12-01T00:00:00Z",
        updatedAt = "2026-12-01T00:00:00Z",
    )
}

@Suppress("TooManyFunctions") // One no-op per editor action.
private object DemoEditor : WorkoutEditorActions {
    override fun toggleEditing() = Unit

    override fun dismissFailure() = Unit

    override fun stepReps(
        setId: String,
        delta: Int,
    ) = Unit

    override fun setWeight(
        setId: String,
        weightKg: Double,
    ) = Unit

    override fun stepHold(
        setId: String,
        delta: Int,
    ) = Unit

    override fun stepCardioDuration(
        setId: String,
        delta: Int,
    ) = Unit

    override fun stepCardioLevel(
        setId: String,
        delta: Int,
    ) = Unit

    override fun setType(
        setId: String,
        type: SetType,
    ) = Unit

    override fun stepRpe(
        setId: String,
        delta: Int,
    ) = Unit

    override fun stepRir(
        setId: String,
        delta: Int,
    ) = Unit

    override fun toggleWarmup(setId: String) = Unit

    override fun deleteSet(setId: String) = Unit

    override fun addSet(entryId: String) = Unit

    override fun addWarmup(entryId: String) = Unit

    override fun deleteExercise(entryId: String) = Unit

    override fun setDate(date: CalendarDate) = Unit

    override fun setNotes(text: String) = Unit

    override fun canMove(
        entryId: String,
        move: ExerciseMove,
    ) = entryId == "e1" && move == ExerciseMove.Down

    override fun move(
        entryId: String,
        move: ExerciseMove,
    ) = Unit

    override fun canLink(entryId: String) = false

    override fun letter(entryId: String) = if (entryId == "e1") "A" else "B"

    override fun link(entryId: String) = Unit

    override fun unlink(entryId: String) = Unit

    override fun delete() = Unit
}

internal object NoPlanEditorActions : PlanEditorActions {
    override fun chooseEmpty() = Unit

    override fun choose(template: Template) = Unit

    override fun repeat(
        session: StrengthSession,
        fallbackTitle: String,
    ) = Unit

    override fun chooseStarter(
        title: String,
        exercises: List<TemplateExercise>,
    ) = Unit

    override fun edit(change: (PlanDraft) -> PlanDraft) = Unit

    override fun addExercise() = Unit

    override fun save() = Unit

    override fun startNow(plan: Plan) = Unit

    override fun later() = Unit

    override fun close() = Unit
}
