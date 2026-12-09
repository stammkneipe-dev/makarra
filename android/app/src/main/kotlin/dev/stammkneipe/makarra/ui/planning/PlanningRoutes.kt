package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.ExercisePicker
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel

/** Routes inside the Kraft tab's graph, so the bar keeps Kraft selected. */
object PlanningRoute {
    const val LIST = "planning"
    const val NEW_TEMPLATE = "planning/template/new"
    private const val TEMPLATE = "planning/template"
    const val ID = "id"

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
        nav.popBackStack(AppDestination.Kraft.name, inclusive = false)
    }
}

/** The plan list and the template editor (new and edit). */
fun NavGraphBuilder.planningRoutes(
    nav: NavHostController,
    deps: PlanningDeps,
    starter: PlanStarter,
    loadExercises: suspend () -> List<Exercise>,
) {
    composable(PlanningRoute.LIST) {
        val model = viewModel { PlanListViewModel(deps.api, deps.clock, deps.onUnauthorized) }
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

                    override fun editTemplate(template: Template) = nav.navigate(PlanningRoute.template(template.id))

                    override fun pause(
                        template: Template,
                        paused: Boolean,
                    ) = model.setPaused(template, paused)

                    override fun dismissFailure() = model.dismissFailure()
                },
            onBack = { nav.popBackStack() },
        )
    }
    composable(PlanningRoute.NEW_TEMPLATE) {
        TemplateEditor(nav, deps, TemplateEditorState.create(), loadExercises)
    }
    composable(PlanningRoute.TEMPLATE_PATTERN) { entry ->
        val id = entry.arguments?.getString(PlanningRoute.ID).orEmpty()
        val template by produceState<Template?>(null, id) {
            value =
                when (val read = signedIn(deps.onUnauthorized) { deps.api.templates() }) {
                    is Call.Ok -> read.value.firstOrNull { it.id == id }
                    is Call.Err -> null
                }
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

/** #154's picker without bike: the server refuses a bike exercise in a template (409 `exercise_kind`). */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun PickScreen(
    load: suspend () -> List<Exercise>,
    onPick: (Exercise) -> Unit,
    onBack: () -> Unit,
) {
    val exercises by produceState(emptyList<Exercise>(), load) {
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

/**
 * The planning part of the Kraft start screen: today's open plans with "Starten" (a program plan too), and
 * the way into the plan list. [more] adds further entries below it.
 */
@Composable
fun KraftPlanning(
    nav: NavHostController,
    deps: PlanningDeps,
    starter: PlanStarter,
    more: @Composable () -> Unit = {},
) {
    val model = viewModel(key = "kraft-plans") { PlanListViewModel(deps.api, deps.clock, deps.onUnauthorized) }
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.load() }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TodayPlans(state.today, state.plans) { starter.start(nav, it) }
        OutlinedButton(
            onClick = { nav.navigate(PlanningRoute.LIST) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.planning_title)) }
        more()
    }
}

/** Today's open plans on the Kraft start screen; "Starten" opens the live workout from the plan. */
@Composable
fun TodayPlans(
    today: CalendarDate?,
    plans: Load<List<Plan>>,
    onStart: (Plan) -> Unit,
) {
    val open =
        when (plans) {
            is Load.Ready -> plans.value.filter { it.plannedOn == today && it.status == PlanStatus.Planned }
            else -> emptyList()
        }
    open.forEach { plan ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.planning_today), style = MaterialTheme.typography.labelLarge)
                    Text(plan.title, style = MaterialTheme.typography.titleMedium)
                }
                Button(onClick = { onStart(plan) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.planning_start))
                }
            }
        }
    }
}
