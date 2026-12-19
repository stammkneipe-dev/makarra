package dev.stammkneipe.makarra.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.canonicalEquipment
import dev.stammkneipe.makarra.model.group
import kotlinx.coroutines.launch

/** Routes under Einstellungen → Studio. String routes: the app graph has no type-safe plugin. */
object StudioRoute {
    const val LIST = "studio"
    private const val DETAIL = "studio/gym"

    fun detail(id: String) = "$DETAIL/$id"

    fun equipment(id: String) = "$DETAIL/$id/equipment"

    fun weights(id: String) = "$DETAIL/$id/weights"

    fun rules(id: String) = "$DETAIL/$id/rules"

    internal const val DETAIL_PATTERN = "$DETAIL/{id}"
    internal const val EQUIPMENT_PATTERN = "$DETAIL/{id}/equipment"
    internal const val WEIGHTS_PATTERN = "$DETAIL/{id}/weights"
    internal const val RULES_PATTERN = "$DETAIL/{id}/rules"
}

fun NavGraphBuilder.studioRoutes(
    nav: NavHostController,
    deps: SettingsDeps,
) {
    composable(StudioRoute.LIST) {
        StudioListScreen(deps.gyms, onOpen = { nav.navigate(StudioRoute.detail(it)) }) { nav.popBackStack() }
    }
    composable(StudioRoute.DETAIL_PATTERN) { entry ->
        val gym = gymOrNull(deps, entry.arguments?.getString("id"))
        if (gym != null) DetailRoute(gym, deps, nav)
    }
    composable(StudioRoute.EQUIPMENT_PATTERN) { entry ->
        val gym = gymOrNull(deps, entry.arguments?.getString("id"))
        if (gym != null) EquipmentRoute(gym, deps) { nav.popBackStack() }
    }
    composable(StudioRoute.WEIGHTS_PATTERN) { entry ->
        val gym = gymOrNull(deps, entry.arguments?.getString("id"))
        if (gym != null) WeightsRoute(gym, deps) { nav.popBackStack() }
    }
    composable(StudioRoute.RULES_PATTERN) { entry ->
        val gym = gymOrNull(deps, entry.arguments?.getString("id"))
        if (gym != null) RulesRoute(gym, deps) { nav.popBackStack() }
    }
}

@Composable
private fun gymOrNull(
    deps: SettingsDeps,
    id: String?,
): Gym? {
    val gyms by deps.gyms.gyms.collectAsStateWithLifecycle()
    return gyms.firstOrNull { it.id == id }
}

@Composable
private fun DetailRoute(
    gym: Gym,
    deps: SettingsDeps,
    nav: NavHostController,
) {
    val scope = rememberCoroutineScope()
    StudioDetailScreen(
        gym,
        StudioDetail(
            onEquipment = { nav.navigate(StudioRoute.equipment(gym.id)) },
            onWeights = { nav.navigate(StudioRoute.weights(gym.id)) },
            onRules = { nav.navigate(StudioRoute.rules(gym.id)) },
            onDelete = {
                scope.launch {
                    deps.gyms.delete(gym.id)
                    nav.popBackStack()
                }
            },
            onBack = { nav.popBackStack() },
        ),
    )
}

@Composable
private fun EquipmentRoute(
    gym: Gym,
    deps: SettingsDeps,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var selected by remember(gym.id) { mutableStateOf(gym.equipmentDetail.toSet()) }
    StudioEquipmentScreen(
        selected = selected,
        onToggle = { id -> selected = if (id in selected) selected - id else selected + id },
        onGroup = { group, on ->
            val ids =
                dev.stammkneipe.makarra.model.EquipmentId.entries
                    .filter { it.group() == group }
                    .toSet()
            selected = if (on) selected + ids else selected - ids
        },
        onSave = {
            scope.launch {
                deps.gyms.saveDetail(gym.id, gym.name, canonicalEquipment(selected))
                onBack()
            }
        },
        onBack = onBack,
    )
}
