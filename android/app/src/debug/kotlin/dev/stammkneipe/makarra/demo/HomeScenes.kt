package dev.stammkneipe.makarra.demo

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.HomeItem
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramEquipment
import dev.stammkneipe.makarra.model.ProgramExperience
import dev.stammkneipe.makarra.model.ProgramWorkout
import dev.stammkneipe.makarra.model.ReadyWorkout
import dev.stammkneipe.makarra.model.WorkoutCategory
import dev.stammkneipe.makarra.ui.home.EquipmentSection
import dev.stammkneipe.makarra.ui.home.LocalHomeEquipment
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanEditorScreen
import dev.stammkneipe.makarra.ui.planning.PlanSheetState
import dev.stammkneipe.makarra.ui.planning.ReadySource
import dev.stammkneipe.makarra.ui.programs.ProgramListActions
import dev.stammkneipe.makarra.ui.programs.ProgramListScreen
import dev.stammkneipe.makarra.ui.programs.ProgramListState

/** Debug-only scenes for ADR-037 (home workouts). No call leaves the device. */
internal object HomeScenes {
    const val PROGRAMS = "home-programs"
    const val PROGRAMS_BODYWEIGHT = "home-programs-bodyweight"
    const val READY = "home-ready"
    const val EQUIPMENT = "home-equipment"

    val all = setOf(PROGRAMS, PROGRAMS_BODYWEIGHT, READY, EQUIPMENT)
}

@Composable
internal fun HomeScene(scene: String) {
    when (scene) {
        HomeScenes.PROGRAMS, HomeScenes.PROGRAMS_BODYWEIGHT -> {
            val equipment = if (scene == HomeScenes.PROGRAMS) HomeEquipment() else HomeEquipment.Bodyweight
            CompositionLocalProvider(LocalHomeEquipment provides equipment) {
                ProgramListScreen(ProgramListState(programs = Load.Ready(demoPrograms())), false, NoProgramActions)
            }
        }
        HomeScenes.READY ->
            CompositionLocalProvider(LocalHomeEquipment provides HomeEquipment.Bodyweight) {
                PlanEditorScreen(
                    PlanSheetState(loaded = true, templates = emptyList(), ready = ReadySource(demoReady())),
                    CalendarDate("2026-12-19"),
                    NoPlanEditorActions,
                )
            }
        else ->
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                var value by remember { mutableStateOf(HomeEquipment(gym = false, items = setOf(HomeItem.Band))) }
                androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 20.dp, vertical = 48.dp)) {
                    EquipmentSection(value) { value = it }
                }
            }
    }
}

private fun t(
    de: String,
    en: String,
) = if (demoEn) en else de

private fun demoPrograms(): List<Program> =
    listOf(
        demoProgram("gzclp", "GZCLP", ProgramEquipment.Gym, listOf(ExerciseEquipment.Barbell, ExerciseEquipment.Machine), 60),
        demoProgram(
            "ganzkoerper-einsteiger-2",
            t("Ganzkörper Einsteiger 2×", "Full Body Beginner 2×"),
            ProgramEquipment.Gym,
            listOf(ExerciseEquipment.Barbell),
            45,
        ),
        demoProgram("zuhause-ganzkoerper-1", t("Zuhause Ganzkörper 1×", "Home Full Body 1×"), ProgramEquipment.Home, emptyList(), 30),
        demoProgram("zuhause-ganzkoerper-2", t("Zuhause Ganzkörper 2×", "Home Full Body 2×"), ProgramEquipment.Home, emptyList(), 25),
        demoProgram(
            "kurzhantel-ganzkoerper-2",
            t("Kurzhantel Ganzkörper 2×", "Dumbbell Full Body 2×"),
            ProgramEquipment.Dumbbells,
            listOf(ExerciseEquipment.Dumbbell, ExerciseEquipment.Kettlebell),
            40,
        ),
    )

private fun demoProgram(
    id: String,
    title: String,
    equipment: ProgramEquipment,
    requires: List<ExerciseEquipment>,
    minutes: Int,
) = Program(
    id = id,
    builtin = true,
    clientRequestId = null,
    title = title,
    description = null,
    experience = ProgramExperience.Beginner,
    equipment = equipment,
    sessionsPerWeek = if (id.endsWith("1")) 1 else 2,
    weeks = 8,
    deloadWeek = null,
    deloadLoadPercent = 70.0,
    displayTitle = title,
    displayDescription = null,
    nextProgramId = null,
    workouts = listOf(ProgramWorkout("w1", 1, "A", "A", emptyList(), minutes)),
    createdAt = "2026-12-19T00:00:00Z",
    updatedAt = "2026-12-19T00:00:00Z",
    categories =
        listOf(
            when (equipment) {
                ProgramEquipment.Gym -> WorkoutCategory.Gym
                ProgramEquipment.Dumbbells -> WorkoutCategory.Dumbbells
                ProgramEquipment.Home -> WorkoutCategory.Home
            },
        ),
    requires = requires,
)

private fun demoReady(): List<ReadyWorkout> =
    listOf(
        ready("zuhause-ganzkoerper-15", t("Zuhause Ganzkörper 15 min", "Home Full Body 15 min"), WorkoutCategory.FullBody, 15),
        ready("zuhause-ganzkoerper-30", t("Zuhause Ganzkörper 30 min", "Home Full Body 30 min"), WorkoutCategory.FullBody, 30),
        ready("zuhause-oberkoerper-15", t("Oberkörper 15 min", "Upper Body 15 min"), WorkoutCategory.UpperBody, 15),
        ready("zuhause-beine-po-15", t("Beine & Po 15 min", "Legs & Glutes 15 min"), WorkoutCategory.LowerBody, 15),
        ready("zuhause-core-10", t("Core 10 min", "Core 10 min"), WorkoutCategory.Core, 10),
        ready(
            "band-ganzkoerper-20",
            t("Band Ganzkörper 20 min", "Band Full Body 20 min"),
            WorkoutCategory.FullBody,
            20,
            listOf(ExerciseEquipment.Band),
        ),
    )

private fun ready(
    id: String,
    title: String,
    focus: WorkoutCategory,
    minutes: Int,
    requires: List<ExerciseEquipment> = emptyList(),
) = ReadyWorkout(id, title, null, listOf(WorkoutCategory.Home, focus), requires, minutes, emptyList())

private object NoProgramActions : ProgramListActions {
    override fun open(program: Program) = Unit

    override fun delete(program: Program) = Unit

    override fun compose() = Unit

    override fun dismissFailure() = Unit

    override fun back() = Unit
}
