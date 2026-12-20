package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.ExercisePicker
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel

/** Routes inside the Kraft tab's graph, so the bar keeps Kraft selected. */
object PlanningRoute {
    const val LIST = "planning"
    const val NEW_TEMPLATE = "planning/template/new"

    /** "Training planen": the source list, then the editor. */
    const val NEW_PLAN = "planning/plan/new"
    private const val TEMPLATE = "planning/template"
    const val ID = "id"
    const val DATE = "date"

    /** The same form for a chosen day; the editor prefills that date instead of today. */
    fun newPlan(date: CalendarDate? = null): String = if (date == null) NEW_PLAN else "$NEW_PLAN?$DATE=${date.iso}"

    internal const val NEW_PLAN_PATTERN = "$NEW_PLAN?$DATE={$DATE}"

    fun template(id: String) = "$TEMPLATE/$id"

    internal const val TEMPLATE_PATTERN = "$TEMPLATE/{$ID}"
}

/** What starting a plan needs: the live workout and Berlin today. Starting goes back to the Kraft screen. */
class PlanStarter(
    private val model: LiveWorkoutViewModel,
    private val today: () -> CalendarDate,
) {
    fun start(
        nav: NavHostController,
        plan: Plan,
    ) {
        model.startPlan(plan, today())
        nav.popBackStack(AppDestination.Today.name, inclusive = false)
    }
}

/** The plan list and the template editor (new and edit). */
fun NavGraphBuilder.planningRoutes(
    nav: NavHostController,
    deps: PlanningDeps,
    starter: PlanStarter,
    loadExercises: suspend () -> List<Exercise>,
    loadExercise: suspend (String) -> Exercise? = { null },
) {
    composable(PlanningRoute.LIST) {
        val model =
            viewModel {
                PlanListViewModel(
                    deps.api,
                    deps.mirror,
                    deps.queue,
                    deps.clock,
                    deps.onUnauthorized,
                )
            }
        val state by model.state.collectAsStateWithLifecycle()
        // Back from the editor: the server's rows replace the list, so a replayed create shows once.
        LaunchedEffect(Unit) { model.load() }
        PlanListScreen(
            state = state,
            actions =
                object : PlanListActions {
                    override fun start(plan: Plan) = starter.start(nav, plan)

                    override fun skip(plan: Plan) = model.skip(plan.id)

                    override fun delete(plan: Plan) = model.delete(plan.id)

                    override fun newTemplate() = nav.navigate(PlanningRoute.NEW_TEMPLATE)

                    override fun newPlan(date: CalendarDate?) = nav.navigate(PlanningRoute.newPlan(date))

                    override fun editTemplate(template: Template) = nav.navigate(PlanningRoute.template(template.id))

                    override fun deleteTemplate(template: Template) = model.deleteTemplate(template)

                    override fun pause(
                        template: Template,
                        paused: Boolean,
                    ) = model.setPaused(template, paused)

                    override fun dismissFailure() = model.dismissFailure()
                },
            onBack = { nav.popBackStack() },
            loadExercise = loadExercise,
        )
    }
    composable(
        PlanningRoute.NEW_PLAN_PATTERN,
        arguments =
            listOf(
                navArgument(PlanningRoute.DATE) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
    ) { entry ->
        PlanSheetRoute(
            nav,
            deps,
            starter,
            loadExercises,
            entry.arguments?.getString(PlanningRoute.DATE)?.let(::CalendarDate),
        )
    }
    composable(PlanningRoute.NEW_TEMPLATE) {
        TemplateEditor(nav, deps, TemplateEditorState.create(), loadExercises)
    }
    composable(PlanningRoute.TEMPLATE_PATTERN) { entry ->
        val id = entry.arguments?.getString(PlanningRoute.ID).orEmpty()
        // The list just refreshed the mirror; offline it is the last known template.
        val template by produceState<Template?>(null, id) {
            value = deps.mirror.templates().firstOrNull { it.id == id }
        }
        template?.let { TemplateEditor(nav, deps, TemplateEditorState.edit(it), loadExercises) }
    }
}

@Composable
private fun TemplateEditor(
    nav: NavHostController,
    deps: PlanningDeps,
    initial: TemplateEditorState,
    loadExercises: suspend () -> List<Exercise>,
) {
    val model = viewModel { TemplateEditorViewModel(initial, deps.api, deps.onUnauthorized) }
    val state by model.state.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf(false) }
    val status = state.status
    LaunchedEffect(status) { if (status is TemplateStatus.Saved) nav.popBackStack() }
    if (picking) {
        PickScreen(
            load = loadExercises,
            onPick = {
                model.addExercise(it)
                picking = false
            },
            onBack = { picking = false },
        )
        return
    }
    TemplateEditorScreen(
        state = state,
        actions = TemplateEditorActions(model) { picking = true },
        onBack = { nav.popBackStack() },
    )
}

@Composable
private fun PlanSheetRoute(
    nav: NavHostController,
    deps: PlanningDeps,
    starter: PlanStarter,
    loadExercises: suspend () -> List<Exercise>,
    plannedOn: CalendarDate? = null,
) {
    val freeTitle = stringResource(R.string.planning_plan_default_title)
    val model = viewModel { PlanEditorViewModel(deps, freeTitle, plannedOn = plannedOn) }
    val state by model.state.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { model.loadTemplates() }
    LaunchedEffect(state.step) {
        when (val step = state.step) {
            PlanSheetStep.Saved -> nav.popBackStack()
            is PlanSheetStep.Start -> starter.start(nav, step.plan)
            else -> Unit
        }
    }
    if (picking) {
        PickScreen(
            load = loadExercises,
            onPick = {
                model.add(it)
                picking = false
            },
            onBack = { picking = false },
        )
        return
    }
    PlanEditorScreen(
        state = state,
        today = DefaultCalendarRules.berlinToday(deps.clock()),
        actions =
            object : PlanEditorActions {
                override fun chooseEmpty() = model.chooseEmpty()

                override fun choose(template: Template) = model.choose(template)

                override fun repeat(
                    session: StrengthSession,
                    fallbackTitle: String,
                ) = model.repeat(session, fallbackTitle)

                override fun chooseStarter(
                    title: String,
                    exercises: List<TemplateExercise>,
                ) = model.chooseStarter(title, exercises)

                override fun edit(change: (PlanDraft) -> PlanDraft) = model.edit(change)

                override fun addExercise() {
                    picking = true
                }

                override fun save() = model.save()

                override fun startNow(plan: Plan) = starter.start(nav, plan)

                override fun later() = model.later()

                override fun close() {
                    nav.popBackStack()
                }
            },
        onReady = model::chooseReady,
    )
}

/** #154's picker without bike: the server refuses a bike exercise in a template (409 `exercise_kind`). */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
internal fun PickScreen(
    load: suspend () -> List<Exercise>,
    onPick: (Exercise) -> Unit,
    onBack: () -> Unit,
) {
    val onlyMine =
        dev.stammkneipe.makarra.ui.exercises.LocalGymScope.current
            ?.onlyMine
    val exercises by produceState(emptyList<Exercise>(), load, onlyMine) {
        value = load().filter { it.kind != ExerciseKind.Bike }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.planning_add_exercise)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding -> ExercisePicker(exercises, onPick, Modifier.padding(padding).fillMaxSize()) }
}
