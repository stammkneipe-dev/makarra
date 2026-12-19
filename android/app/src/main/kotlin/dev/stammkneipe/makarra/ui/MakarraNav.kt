package dev.stammkneipe.makarra.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.exercises.CatalogDeps
import dev.stammkneipe.makarra.ui.exercises.CatalogEntry
import dev.stammkneipe.makarra.ui.exercises.CatalogRoute
import dev.stammkneipe.makarra.ui.exercises.catalogRoutes

/**
 * The four top-level screens (PLAN.md section 11), in bar order. Each is a nested graph, [graph]; its first
 * screen is the route [name]. Screens opened from a tab live inside that tab's graph, so the bar can read the
 * selected tab from the back stack.
 */
enum class AppDestination(
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
) {
    Kraft(R.string.destination_kraft, R.drawable.ic_tab_kraft),
    Tracking(R.string.destination_tracking, R.drawable.ic_tab_tracking),
    History(R.string.destination_history, R.drawable.ic_tab_history),
    Settings(R.string.destination_settings, R.drawable.ic_tab_settings),
    ;

    val graph: String
        get() = "tab/$name"

    companion object {
        /** The tab whose graph holds [destination]; Kraft before the first frame has a destination. */
        fun of(destination: NavDestination?): AppDestination =
            destination?.hierarchy?.firstNotNullOfOrNull { node -> entries.firstOrNull { it.graph == node.route } }
                ?: Kraft
    }
}

/**
 * What a tab shows: its first screen, and the routes it opens below itself. Those routes join the tab's
 * graph, so the bar keeps the tab selected while they are open.
 */
class TabContent(
    val start: @Composable (NavHostController) -> Unit,
    val routes: NavGraphBuilder.(NavHostController) -> Unit = {},
    val hideBottomBarAtStart: @Composable () -> Boolean = { false },
)

/** From this width the shell uses a navigation rail instead of a bottom bar (PLAN.md section 11). */
const val RAIL_MIN_WIDTH_DP = 840

/** A tap on a home screen widget: open [destination]. [id] makes tapping the same tab a new event. */
data class WidgetOpen(
    val destination: AppDestination,
    val id: Long,
)

/** A screen inside a tab to open from outside the shell, e.g. the onboarding's plan; [id] makes each a new event. */
data class RouteOpen(
    val destination: AppDestination,
    val route: String,
    val id: Long,
)

/** Bar or rail, chosen from the window width in dp. */
enum class NavLayout {
    Bar,
    Rail,
    ;

    companion object {
        fun forWidth(widthDp: Int): NavLayout = if (widthDp >= RAIL_MIN_WIDTH_DP) Rail else Bar
    }
}

/**
 * The signed-in shell: four destinations; one without a screen yet is empty with its title. The labels are
 * text, so TalkBack reads them; each has a decorative icon.
 * [screens] supplies the destinations that have content, so tests can show the shell alone.
 */
@Composable
fun MakarraNav(
    navController: NavHostController = rememberNavController(),
    catalog: CatalogDeps? = null,
    screens: Map<AppDestination, TabContent> = emptyMap(),
    open: WidgetOpen? = null,
    route: RouteOpen? = null,
) {
    val entry by navController.currentBackStackEntryAsState()
    // From the back stack, not remembered: a nested route (the catalog under Einstellungen) keeps its tab.
    val current = AppDestination.of(entry?.destination)
    val select = { destination: AppDestination ->
        navController.navigate(destination.graph) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val host = @Composable { modifier: Modifier ->
        ShellHost(navController, catalog, screens, open?.destination ?: AppDestination.Kraft, modifier)
    }

    OpenFromOutside(navController, open, route, select)

    val widthDp =
        with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.width
                .toDp()
                .value
                .toInt()
        }
    when (NavLayout.forWidth(widthDp)) {
        NavLayout.Bar ->
            Scaffold(
                bottomBar = {
                    val root = entry?.destination?.route == current.name
                    if (root && screens[current]?.hideBottomBarAtStart?.invoke() == true) return@Scaffold
                    NavigationBar {
                        AppDestination.entries.forEach { destination ->
                            NavigationBarItem(
                                selected = destination == current,
                                onClick = { select(destination) },
                                icon = { TabIcon(destination) },
                                label = { Label(destination) },
                                colors = barColors(),
                            )
                        }
                    }
                },
            ) { padding -> host(Modifier.padding(padding)) }
        NavLayout.Rail ->
            Row(Modifier.fillMaxSize()) {
                NavigationRail {
                    AppDestination.entries.forEach { destination ->
                        NavigationRailItem(
                            selected = destination == current,
                            onClick = { select(destination) },
                            icon = { TabIcon(destination) },
                            label = { Label(destination) },
                            colors = railColors(),
                        )
                    }
                }
                host(Modifier.weight(1f))
            }
    }
}

/** A widget tap or a screen opened from outside the shell (the onboarding's plan); a new id opens it again. */
@Composable
private fun OpenFromOutside(
    navController: NavHostController,
    open: WidgetOpen?,
    route: RouteOpen?,
    select: (AppDestination) -> Unit,
) {
    // A widget tap after the first frame: the NavHost keeps its first start destination, so navigate.
    LaunchedEffect(open) {
        val destination = open?.destination ?: return@LaunchedEffect
        val currentDestination = navController.currentBackStackEntry?.destination ?: return@LaunchedEffect
        if (AppDestination.of(currentDestination) != destination) select(destination)
    }
    LaunchedEffect(route) {
        val target = route ?: return@LaunchedEffect
        val current = navController.currentBackStackEntry ?: return@LaunchedEffect
        if (AppDestination.of(current.destination) != target.destination) select(target.destination)
        navController.navigate(target.route)
    }
}

@Composable
private fun ShellHost(
    navController: NavHostController,
    catalog: CatalogDeps?,
    screens: Map<AppDestination, TabContent>,
    start: AppDestination,
    modifier: Modifier,
) {
    NavHost(navController, startDestination = start.graph, modifier = modifier) {
        AppDestination.entries.forEach { destination ->
            navigation(startDestination = destination.name, route = destination.graph) {
                composable(destination.name) {
                    // #154: the catalog opens from Einstellungen; the bar keeps four destinations.
                    val entry =
                        catalog
                            ?.takeIf { destination == AppDestination.Settings }
                            ?.let { @Composable { CatalogEntry { navController.navigate(CatalogRoute.LIST) } } }
                    screens[destination]?.start?.invoke(navController) ?: EmptyScreen(destination, entry)
                }
                screens[destination]?.routes?.invoke(this, navController)
                if (destination == AppDestination.Settings) catalog?.let { catalogRoutes(navController, it) }
            }
        }
    }
}

// `kraft` is the tab tint (docs/ios/design-tokens.md), not Material's default secondary.
@Composable
private fun barColors() =
    NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
    )

@Composable
private fun railColors() =
    NavigationRailItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
    )

@Composable
private fun Label(destination: AppDestination) {
    // One line, ellipsized: at font scale 2.0 a long label shortens instead of clipping the bar.
    Text(stringResource(destination.title), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Decorative; the label next to it is what TalkBack reads. */
@Composable
private fun TabIcon(destination: AppDestination) {
    Icon(painter = painterResource(destination.icon), contentDescription = null)
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun EmptyScreen(
    destination: AppDestination,
    content: (@Composable () -> Unit)? = null,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(destination.title)) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding -> Box(Modifier.padding(padding).fillMaxSize()) { content?.invoke() } }
}
