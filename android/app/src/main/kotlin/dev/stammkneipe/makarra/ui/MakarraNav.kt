package dev.stammkneipe.makarra.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
import dev.stammkneipe.makarra.ui.exercises.catalogRoutes
import dev.stammkneipe.makarra.ui.profile.ProfileRoute

/**
 * The four top-level screens (PLAN.md section 11), in bar order: Heute, Plan, Coach, Fortschritt.
 * Each is a nested graph, [graph]; its first screen is the route [name]. Screens opened from a tab live
 * inside that tab's graph, so the bar can read the selected tab from the back stack.
 */
enum class AppDestination(
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
) {
    Today(R.string.destination_today, R.drawable.ic_tab_kraft),
    Plan(R.string.destination_plan, R.drawable.ic_tab_plan),
    Coach(R.string.destination_coach, R.drawable.ic_tab_coach),
    Progress(R.string.destination_progress, R.drawable.ic_tab_tracking),
    ;

    val graph: String
        get() = "tab/$name"

    companion object {
        /** The tab whose graph holds [destination]; null outside the tabs (Profil) and before the first frame. */
        fun of(destination: NavDestination?): AppDestination? =
            destination?.hierarchy?.firstNotNullOfOrNull { node -> entries.firstOrNull { it.graph == node.route } }
    }
}

/**
 * What a tab shows: its first screen, and the routes it opens below itself. Those routes join the tab's
 * graph, so the bar keeps the tab selected while they are open.
 */
class TabContent(
    val start: @Composable (NavHostController) -> Unit,
    val routes: NavGraphBuilder.(NavHostController) -> Unit = {},
    val minimizeTabsOnScroll: @Composable () -> Boolean = { false },
)

/** From this width the shell uses a navigation rail instead of a bottom bar (PLAN.md section 11). */
const val RAIL_MIN_WIDTH_DP = 840

/** A tap on a home screen widget: open [destination], then [route] inside it. [id] makes a repeat a new event. */
data class WidgetOpen(
    val destination: AppDestination,
    val id: Long,
    val route: String? = null,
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

/** The profile entry in a main page's top bar; null where the page has its own menu (the chat). */
val LocalProfileAccess = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

/**
 * Switches to another destination and opens [route] below it. Today delegates planning, program and
 * stats details to their owning tabs instead of keeping a second copy.
 */
val LocalTabOpen = staticCompositionLocalOf<(AppDestination, String?) -> Unit> { { _, _ -> } }

/**
 * The signed-in shell: four destinations and the profile, which is not a tab. The labels are text, so
 * TalkBack reads them; each has a decorative icon. [screens] supplies the destinations that have content,
 * [profile] the profile graph, so tests can show the shell alone.
 */
@Suppress("LongParameterList", "LongMethod") // Shell entry point: four tabs, profile, and the two outside intents.
@Composable
fun MakarraNav(
    navController: NavHostController = rememberNavController(),
    catalog: CatalogDeps? = null,
    screens: Map<AppDestination, TabContent> = emptyMap(),
    profile: TabContent? = null,
    profileName: suspend () -> String? = { null },
    open: WidgetOpen? = null,
    route: RouteOpen? = null,
) {
    val entry by navController.currentBackStackEntryAsState()
    // From the back stack, not remembered: a nested route (the catalog under Profil) keeps its tab.
    val current = AppDestination.of(entry?.destination)
    val inProfile = entry?.destination?.hierarchy?.any { it.route == ProfileRoute.GRAPH } == true
    val select = { destination: AppDestination ->
        navController.navigate(destination.graph) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val initials by produceState<String?>(null, profileName) { value = profileName()?.let(::initialsOf) }
    val accessWithInitials: @Composable () -> Unit = {
        ProfileAccess(initials) { navController.navigate(ProfileRoute.ROOT) }
    }
    val openTab: (AppDestination, String?) -> Unit = { destination, route ->
        if (destination != current) select(destination)
        route?.let(navController::navigate)
    }
    val host = @Composable { modifier: Modifier ->
        CompositionLocalProvider(
            LocalProfileAccess provides accessWithInitials,
            LocalTabOpen provides openTab,
        ) {
            ShellHost(
                navController,
                catalog,
                screens,
                profile,
                open?.destination ?: AppDestination.Today,
                modifier,
            )
        }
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
        NavLayout.Bar -> {
            val root = entry?.destination?.route == current?.name
            val minimize = root && current?.let { screens[it] }?.minimizeTabsOnScroll?.invoke() == true
            PhoneTabs(minimize, showTabs = !inProfile, host = host) {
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
            }
        }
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
        val target = open ?: return@LaunchedEffect
        val currentDestination = navController.currentBackStackEntry?.destination ?: return@LaunchedEffect
        if (AppDestination.of(currentDestination) != target.destination) select(target.destination)
        target.route?.let(navController::navigate)
    }
    LaunchedEffect(route) {
        val target = route ?: return@LaunchedEffect
        val current = navController.currentBackStackEntry ?: return@LaunchedEffect
        if (AppDestination.of(current.destination) != target.destination) select(target.destination)
        navController.navigate(target.route)
    }
}

@Suppress("LongParameterList") // One host: tabs, profile, catalog, start destination and modifier.
@Composable
private fun ShellHost(
    navController: NavHostController,
    catalog: CatalogDeps?,
    screens: Map<AppDestination, TabContent>,
    profile: TabContent?,
    start: AppDestination,
    modifier: Modifier,
) {
    NavHost(navController, startDestination = start.graph, modifier = modifier) {
        AppDestination.entries.forEach { destination ->
            navigation(startDestination = destination.name, route = destination.graph) {
                composable(destination.name) {
                    screens[destination]?.start?.invoke(navController) ?: EmptyScreen(destination)
                }
                screens[destination]?.routes?.invoke(this, navController)
            }
        }
        navigation(startDestination = ProfileRoute.ROOT, route = ProfileRoute.GRAPH) {
            composable(ProfileRoute.ROOT) {
                profile?.start?.invoke(navController) ?: EmptyScreen(null)
            }
            profile?.routes?.invoke(this, navController)
            // #154: the catalog opens from Profil → Einstellungen; the bar keeps four destinations.
            catalog?.let { catalogRoutes(navController, it) }
        }
    }
}

/** Initials for the profile entry: first letters of up to two name words, or nothing (neutral person). */
fun initialsOf(name: String): String =
    name
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString("") { it.first().uppercase() }

private const val LARGE_NAV_TEXT = 1.5f

/** The round profile entry: initials when a display name is known, a person icon otherwise. */
@Composable
fun ProfileAccess(
    initials: String? = null,
    open: () -> Unit,
) {
    val label = stringResource(R.string.profile_open)
    IconButton(open, Modifier.size(48.dp)) {
        if (initials.isNullOrEmpty() || LocalDensity.current.fontScale >= LARGE_NAV_TEXT) {
            Icon(painterResource(R.drawable.ic_profile), contentDescription = label)
        } else {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.onSurface,
                contentColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.size(38.dp).semantics { contentDescription = label },
            ) {
                Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                    Text(initials, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

// `kraft` is the tab tint (docs/ios/design-tokens.md), not Material's default secondary.
@Composable
private fun barColors() =
    NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.primary,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
    )

@Composable
private fun railColors() =
    NavigationRailItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.primary,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
    )

@Composable
private fun Label(destination: AppDestination) {
    val type = MaterialTheme.typography.labelMedium
    val space =
        with(LocalDensity.current) {
            if (fontScale >= LARGE_NAV_TEXT) Modifier.heightIn(min = type.lineHeight.toDp() * 2) else Modifier
        }
    Text(
        stringResource(destination.title),
        modifier = space,
        textAlign = TextAlign.Center,
        style = type.copy(hyphens = Hyphens.Auto),
    )
}

/** Decorative; the label next to it is what TalkBack reads. */
@Composable
private fun TabIcon(destination: AppDestination) {
    Icon(painter = painterResource(destination.icon), contentDescription = null)
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun EmptyScreen(destination: AppDestination?) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { destination?.let { Text(stringResource(it.title)) } },
                actions = { LocalProfileAccess.current?.invoke() },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding -> Box(Modifier.padding(padding).fillMaxSize()) }
}
