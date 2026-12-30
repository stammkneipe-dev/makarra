package dev.stammkneipe.makarra.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dev.stammkneipe.makarra.model.Gym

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
        StudioListScreen(deps.gyms, onNavigate = { nav.navigate(it) }) { nav.popBackStack() }
    }
    composable(StudioRoute.DETAIL_PATTERN) { entry ->
        val gym = gymOrNull(deps, entry.arguments?.getString("id"))
        if (gym != null) {
            StudioDetailScreen(gym, deps.gyms, { nav.navigate(it) }) { nav.popBackStack() }
        }
    }
    composable(StudioRoute.EQUIPMENT_PATTERN) { entry ->
        val gym = gymOrNull(deps, entry.arguments?.getString("id"))
        if (gym != null) EquipmentRoute(gym, deps) { nav.popBackStack() }
    }
    composable(StudioRoute.WEIGHTS_PATTERN) { entry ->
        val gym = gymOrNull(deps, entry.arguments?.getString("id"))
        if (gym != null) {
            WeightsRoute(gym, deps, onEquipment = { nav.navigate(StudioRoute.equipment(gym.id)) }) {
                nav.popBackStack()
            }
        }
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
private fun EquipmentRoute(
    gym: Gym,
    deps: SettingsDeps,
    onBack: () -> Unit,
) {
    StudioEquipmentScreen(
        initial = gym.equipmentDetail,
        onSave = { deps.gyms.saveDetail(gym.id, gym.name, it) },
        onBack = onBack,
    )
}
