package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.data.MirrorRepository
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.ui.JournalLink

/** What the catalog screens need from the app graph. [onUnauthorized] is the one sign-out of PLAN.md section 10. */
class CatalogDeps(
    val mirror: MirrorRepository,
    val api: MakarraApi,
    val gymQuery: () -> String? = { null },
    val onUnauthorized: suspend () -> Unit,
)

/** The catalog's routes. String routes: `:app` has no serialization plugin for type-safe ones. */
object CatalogRoute {
    const val LIST = "catalog"
    const val NEW = "catalog/new"
    private const val DETAIL = "catalog/exercise"
    private const val EDIT = "catalog/edit"
    private const val SETTINGS = "catalog/settings"
    const val ID = "id"

    fun detail(id: String) = "$DETAIL/$id"

    fun edit(id: String) = "$EDIT/$id"

    fun settings(id: String) = "$SETTINGS/$id"

    internal const val DETAIL_PATTERN = "$DETAIL/{$ID}"
    internal const val EDIT_PATTERN = "$EDIT/{$ID}"
    internal const val SETTINGS_PATTERN = "$SETTINGS/{$ID}"
}

/** The row under Einstellungen that opens the catalog. */
@Composable
fun CatalogEntry(onOpen: () -> Unit) {
    JournalLink(
        stringResource(R.string.catalog_title),
        supporting = stringResource(R.string.catalog_entry_summary),
        onClick = onOpen,
    )
}

/** List, detail, own-exercise editor (new and edit), and machine settings. */
fun NavGraphBuilder.catalogRoutes(
    nav: NavHostController,
    deps: CatalogDeps,
) {
    listRoute(nav, deps)
    detailRoute(nav, deps)
    editorRoutes(nav, deps)
    settingsRoute(nav, deps)
}

private fun NavGraphBuilder.listRoute(
    nav: NavHostController,
    deps: CatalogDeps,
) {
    composable(CatalogRoute.LIST) {
        val model = viewModel { ExerciseListViewModel(deps.mirror, deps.gymQuery, deps.onUnauthorized) }
        val state by model.state.collectAsStateWithLifecycle()
        // Back from the editor: the mirror may hold a new row.
        LaunchedEffect(Unit) { model.reload() }
        ExerciseListScreen(
            state = state,
            actions =
                ExerciseListActions(
                    onQuery = model::search,
                    onRefresh = model::refresh,
                    onOpen = { nav.navigate(CatalogRoute.detail(it.id)) },
                    onNew = { nav.navigate(CatalogRoute.NEW) },
                    onFiltersChange = model::setFilters,
                    onClearFilters = model::clearFilters,
                ),
            onBack = { nav.popBackStack() },
        )
    }
}

private fun NavGraphBuilder.detailRoute(
    nav: NavHostController,
    deps: CatalogDeps,
) {
    composable(CatalogRoute.DETAIL_PATTERN) { entry ->
        val id = entry.arguments?.getString(CatalogRoute.ID).orEmpty()
        val model = viewModel { ExerciseDetailViewModel(id, deps.mirror) }
        val state by model.state.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { model.load() }
        ExerciseDetailScreen(
            state = state,
            onBack = { nav.popBackStack() },
            onEdit = { nav.navigate(CatalogRoute.edit(it.id)) },
            onSettings = { nav.navigate(CatalogRoute.settings(it.id)) },
        )
    }
}

private fun NavGraphBuilder.editorRoutes(
    nav: NavHostController,
    deps: CatalogDeps,
) {
    composable(CatalogRoute.NEW) {
        Editor(nav, deps, OwnExerciseEditorState.create())
    }
    composable(CatalogRoute.EDIT_PATTERN) { entry ->
        val id = entry.arguments?.getString(CatalogRoute.ID).orEmpty()
        val model = viewModel { ExerciseDetailViewModel(id, deps.mirror) }
        val state by model.state.collectAsStateWithLifecycle()
        when (val detail = state) {
            is ExerciseDetailState.Shown -> Editor(nav, deps, OwnExerciseEditorState.edit(detail.exercise))
            ExerciseDetailState.Loading, ExerciseDetailState.Missing ->
                ExerciseDetailScreen(detail, onBack = { nav.popBackStack() })
        }
    }
}

private fun NavGraphBuilder.settingsRoute(
    nav: NavHostController,
    deps: CatalogDeps,
) {
    composable(CatalogRoute.SETTINGS_PATTERN) { entry ->
        val id = entry.arguments?.getString(CatalogRoute.ID).orEmpty()
        val model = viewModel { MachineSettingsViewModel(id, deps.api, deps.onUnauthorized) }
        val state by model.state.collectAsStateWithLifecycle()
        val name by produceState("", id) {
            value =
                deps.mirror
                    .exercises()
                    .firstOrNull { it.id == id }
                    ?.displayName
                    .orEmpty()
        }
        MachineSettingsScreen(
            title = name,
            state = state,
            actions =
                SettingsActions(
                    onAdd = { model.add() },
                    onChange = model::change,
                    onRemove = model::remove,
                    onSave = model::save,
                ),
            onBack = { nav.popBackStack() },
        )
    }
}

@Composable
private fun Editor(
    nav: NavHostController,
    deps: CatalogDeps,
    initial: OwnExerciseEditorState,
) {
    val model = viewModel { OwnExerciseEditorViewModel(initial, deps.api, deps.mirror, deps.onUnauthorized) }
    val state by model.state.collectAsStateWithLifecycle()
    val status = state.status
    LaunchedEffect(status) { if (status is EditorStatus.Saved) nav.popBackStack() }
    OwnExerciseEditor(state = state, onChange = model::edit, onSave = model::save, onBack = { nav.popBackStack() })
}
